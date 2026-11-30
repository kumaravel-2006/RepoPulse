#!/usr/bin/env python3
"""Lightweight Python static analyzer for RepoPulse using built-in `ast` and `radon`.

Outputs a JSON array matching RepoPulse's `JavaFileAnalysis` DTO schema so Python
repositories can reuse the existing dependency graph, code smell, and risk engines.
"""

from __future__ import annotations

import argparse
import ast
import json
import math
import os
import sys
from pathlib import Path
from typing import Any

try:
    from radon.complexity import cc_visit  # type: ignore
    HAS_RADON = True
except ImportError:
    HAS_RADON = False

IGNORED_DIRS = {
    ".git",
    ".hg",
    ".svn",
    "__pycache__",
    ".venv",
    "venv",
    "env",
    ".env",
    "node_modules",
    ".tox",
    ".pytest_cache",
    ".mypy_cache",
    "dist",
    "build",
    "site-packages",
}

DEFAULT_LONG_METHOD_THRESHOLD = 50
MIN_LONG_METHOD_THRESHOLD = 30
MAX_LONG_METHOD_THRESHOLD = 100
MIN_METHOD_SAMPLE_SIZE = 10

DEFAULT_LARGE_CLASS_THRESHOLD = 300
MIN_LARGE_CLASS_THRESHOLD = 150
MAX_LARGE_CLASS_THRESHOLD = 600
MIN_CLASS_SAMPLE_SIZE = 5

DEFAULT_DEEP_NESTING_THRESHOLD = 4
DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD = 4

SMALL_REPO_MAX_LOC = 1500
MEDIUM_REPO_MAX_LOC = 15000

NESTING_NODES = (
    ast.If,
    ast.For,
    ast.AsyncFor,
    ast.While,
    ast.With,
    ast.AsyncWith,
    ast.Try,
)
if hasattr(ast, "Match"):
    NESTING_NODES = NESTING_NODES + (ast.Match,)  # type: ignore[assignment]


def find_python_files(repo_root: Path) -> list[Path]:
    """Recursively find all .py files under repo_root, skipping ignored directories."""
    py_files: list[Path] = []
    for root, dirs, files in os.walk(repo_root):
        dirs[:] = sorted(d for d in dirs if d not in IGNORED_DIRS and not d.startswith("."))
        for filename in sorted(files):
            if filename.endswith(".py"):
                py_files.append(Path(root) / filename)
    return py_files


def path_to_module_and_package(file_path: Path, repo_root: Path) -> tuple[str, str]:
    """Convert a file path into (dotted_module_name, dotted_package_name)."""
    rel = file_path.resolve().relative_to(repo_root.resolve())
    parts = list(rel.parts)
    if parts[-1] == "__init__.py":
        module_parts = parts[:-1] or [repo_root.name]
    else:
        module_parts = parts[:-1] + [parts[-1][:-3]]
    module_name = ".".join(module_parts)
    package_name = ".".join(module_parts[:-1]) if len(module_parts) > 1 else module_name
    return module_name, package_name


def build_repo_symbol_index(
    py_files: list[Path], repo_root: Path
) -> tuple[dict[str, str], set[str]]:
    """Build a mapping of known internal module/class symbols for dependency resolution."""
    module_to_package: dict[str, str] = {}
    known_symbols: set[str] = set()

    for py_file in py_files:
        module_name, package_name = path_to_module_and_package(py_file, repo_root)
        module_to_package[module_name] = package_name
        known_symbols.add(module_name)
        try:
            source = py_file.read_text(encoding="utf-8")
            tree = ast.parse(source, filename=str(py_file))
            for node in ast.walk(tree):
                if isinstance(node, ast.ClassDef):
                    known_symbols.add(node.name)
                    known_symbols.add(f"{module_name}.{node.name}")
        except (SyntaxError, UnicodeDecodeError, OSError):
            continue

    return module_to_package, known_symbols


def fallback_complexity(node: ast.AST) -> int:
    """Compute basic McCabe cyclomatic complexity via AST when radon is unavailable."""
    complexity = 1
    for child in ast.walk(node):
        if isinstance(child, (ast.If, ast.While, ast.For, ast.AsyncFor, ast.ExceptHandler, ast.With, ast.AsyncWith, ast.IfExp)):
            complexity += 1
        elif isinstance(child, ast.BoolOp):
            complexity += max(0, len(child.values) - 1)
        elif isinstance(child, ast.comprehension):
            complexity += 1 + len(child.ifs)
        elif hasattr(ast, "Match") and isinstance(child, ast.Match):
            complexity += len(child.cases)
    return complexity


def radon_complexity_map(source: str) -> dict[tuple[str, int], int]:
    """Return {(function_name, lineno): complexity} using radon if available."""
    if not HAS_RADON:
        return {}
    mapping: dict[tuple[str, int], int] = {}
    try:
        for block in cc_visit(source):
            mapping[(block.name, block.lineno)] = int(block.complexity)
    except Exception:
        return {}
    return mapping


def compute_max_nesting_depth(node: ast.AST, depth: int = 0) -> int:
    """Compute maximum control-flow nesting depth inside a function/method AST node."""
    max_depth = depth
    for child in ast.iter_child_nodes(node):
        if isinstance(child, (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)):
            continue
        next_depth = depth + 1 if isinstance(child, NESTING_NODES) else depth
        max_depth = max(max_depth, compute_max_nesting_depth(child, next_depth))
    return max_depth


def normalize_function_body(node: ast.FunctionDef | ast.AsyncFunctionDef) -> str:
    """Produce a normalized AST representation of a function body for duplicate detection."""
    stmts = list(node.body)
    if (
        stmts
        and isinstance(stmts[0], ast.Expr)
        and isinstance(stmts[0].value, ast.Constant)
        and isinstance(stmts[0].value.value, str)
    ):
        stmts = stmts[1:]
    if len(stmts) < 3:
        return ""
    return "|".join(ast.dump(stmt, include_attributes=False) for stmt in stmts)


def extract_parameters(node: ast.FunctionDef | ast.AsyncFunctionDef, is_method: bool) -> list[str]:
    """Extract parameter names, excluding `self`/`cls` for class methods."""
    args = node.args
    params: list[str] = [a.arg for a in args.posonlyargs] + [a.arg for a in args.args]
    if is_method and params and params[0] in ("self", "cls"):
        params = params[1:]
    if args.vararg:
        params.append(f"*{args.vararg.arg}")
    params.extend(a.arg for a in args.kwonlyargs)
    if args.kwarg:
        params.append(f"**{args.kwarg.arg}")
    return params


def extract_internal_dependencies(
    tree: ast.Module,
    current_module: str,
    known_symbols: set[str],
) -> list[str]:
    """Collect sorted internal repository dependencies referenced by imports."""
    deps: set[str] = set()
    current_pkg_parts = current_module.split(".")[:-1]

    for node in ast.walk(tree):
        if isinstance(node, ast.Import):
            for alias in node.names:
                if alias.name in known_symbols and alias.name != current_module:
                    deps.add(alias.name)
        elif isinstance(node, ast.ImportFrom):
            base_module = node.module or ""
            if node.level > 0:
                up = node.level - 1
                prefix = current_pkg_parts[: max(0, len(current_pkg_parts) - up)]
                base_module = ".".join(prefix + ([base_module] if base_module else []))

            if base_module in known_symbols and base_module != current_module:
                deps.add(base_module)
            for alias in node.names:
                candidate = f"{base_module}.{alias.name}" if base_module else alias.name
                if candidate in known_symbols and candidate != current_module:
                    deps.add(candidate)
                elif alias.name in known_symbols:
                    deps.add(alias.name)

    return sorted(deps)


def extract_self_fields_used(func_node: ast.AST) -> set[str]:
    """Collect `self.<attr>` names accessed inside a method."""
    fields: set[str] = set()
    for child in ast.walk(func_node):
        if (
            isinstance(child, ast.Attribute)
            and isinstance(child.value, ast.Name)
            and child.value.id == "self"
        ):
            fields.add(child.attr)
    return fields


def compute_class_cohesion(class_node: ast.ClassDef) -> tuple[int, int, int, float]:
    """Compute field count and LCOM-style method-pair cohesion for a Python class."""
    class_fields: set[str] = set()
    method_fields: list[set[str]] = []

    for item in class_node.body:
        if isinstance(item, ast.Assign):
            for target in item.targets:
                if isinstance(target, ast.Name):
                    class_fields.add(target.id)
        elif isinstance(item, ast.AnnAssign) and isinstance(item.target, ast.Name):
            class_fields.add(item.target.id)
        elif isinstance(item, (ast.FunctionDef, ast.AsyncFunctionDef)):
            used = extract_self_fields_used(item)
            class_fields.update(used)
            method_fields.append(used)

    n = len(method_fields)
    total_pairs = n * (n - 1) // 2
    if total_pairs == 0:
        return len(class_fields), 0, 0, 1.0

    shared_pairs = 0
    for i in range(n):
        for j in range(i + 1, n):
            if method_fields[i] & method_fields[j]:
                shared_pairs += 1

    cohesion = round(shared_pairs / total_pairs, 4)
    return len(class_fields), shared_pairs, total_pairs, cohesion


def is_empty_except(handler: ast.ExceptHandler) -> bool:
    """Return True if an except block only contains pass or ellipsis (...)."""
    if not handler.body:
        return True
    if len(handler.body) == 1:
        stmt = handler.body[0]
        if isinstance(stmt, ast.Pass):
            return True
        if (
            isinstance(stmt, ast.Expr)
            and isinstance(stmt.value, ast.Constant)
            and stmt.value.value is Ellipsis
        ):
            return True
    return False


def build_method_analysis(
    node: ast.FunctionDef | ast.AsyncFunctionDef,
    class_name: str,
    is_method: bool,
    cc_map: dict[tuple[str, int], int],
) -> dict[str, Any]:
    """Build a dict matching JavaMethodAnalysis."""
    params = extract_parameters(node, is_method)
    loc = max(1, (node.end_lineno or node.lineno) - node.lineno + 1)
    complexity = cc_map.get((node.name, node.lineno))
    if complexity is None:
        complexity = fallback_complexity(node)
    return_type = ast.unparse(node.returns) if node.returns is not None else ""

    return {
        "className": class_name,
        "name": node.name,
        "returnType": return_type,
        "parameters": params,
        "parameterCount": len(params),
        "loc": loc,
        "complexity": complexity,
        "maxNestingDepth": compute_max_nesting_depth(node),
        "lineNumber": node.lineno,
        "normalizedBody": normalize_function_body(node),
    }


def percentile(sorted_values: list[int], p: float) -> float:
    """Compute linear-interpolated percentile on a non-empty sorted list."""
    n = len(sorted_values)
    if n == 1:
        return float(sorted_values[0])
    index = p * (n - 1)
    lower = math.floor(index)
    upper = math.ceil(index)
    if lower == upper:
        return float(sorted_values[lower])
    fraction = index - lower
    return sorted_values[lower] + fraction * (sorted_values[upper] - sorted_values[lower])


def compute_clamped_upper_fence(
    sorted_values: list[int],
    min_floor: int,
    max_ceiling: int,
) -> int:
    """Compute Tukey upper fence (Q3 + 1.5 * IQR) clamped to [min_floor, max_ceiling]."""
    q1 = percentile(sorted_values, 0.25)
    q3 = percentile(sorted_values, 0.75)
    iqr = q3 - q1
    fence = round(q3 + 1.5 * iqr)
    return max(min_floor, min(max_ceiling, fence))


def estimate_thresholds_by_repo_size(total_loc: int) -> tuple[int, int]:
    """Size-tiered fallback for (long_method_threshold, large_class_threshold)."""
    if total_loc <= 0:
        return DEFAULT_LONG_METHOD_THRESHOLD, DEFAULT_LARGE_CLASS_THRESHOLD
    if total_loc < SMALL_REPO_MAX_LOC:
        return MIN_LONG_METHOD_THRESHOLD, MIN_LARGE_CLASS_THRESHOLD
    if total_loc <= MEDIUM_REPO_MAX_LOC:
        return DEFAULT_LONG_METHOD_THRESHOLD, DEFAULT_LARGE_CLASS_THRESHOLD
    return 75, 450


def calculate_adaptive_thresholds(extracted_files: list[dict[str, Any]]) -> tuple[int, int]:
    """Calculate clamped adaptive (long_method, large_class) thresholds across parsed files."""
    valid_files = [f for f in extracted_files if f["result"].get("error") is None]
    total_loc = sum(f["result"]["loc"] for f in valid_files)
    tier_long_method, tier_large_class = estimate_thresholds_by_repo_size(total_loc)

    method_locs = sorted(
        m["loc"]
        for f in valid_files
        for m in f["result"]["methods"]
        if m["loc"] > 0
    )
    class_locs = sorted(
        c["loc"]
        for f in valid_files
        for c in f["result"]["classMetrics"]
        if c["loc"] > 0
    )

    long_method_threshold = (
        compute_clamped_upper_fence(method_locs, MIN_LONG_METHOD_THRESHOLD, MAX_LONG_METHOD_THRESHOLD)
        if len(method_locs) >= MIN_METHOD_SAMPLE_SIZE
        else tier_long_method
    )
    large_class_threshold = (
        compute_clamped_upper_fence(class_locs, MIN_LARGE_CLASS_THRESHOLD, MAX_LARGE_CLASS_THRESHOLD)
        if len(class_locs) >= MIN_CLASS_SAMPLE_SIZE
        else tier_large_class
    )
    return long_method_threshold, large_class_threshold


def detect_smells(
    tree: ast.Module,
    methods: list[dict[str, Any]],
    class_metrics: list[dict[str, Any]],
    module_name: str,
    long_method_threshold: int = DEFAULT_LONG_METHOD_THRESHOLD,
    large_class_threshold: int = DEFAULT_LARGE_CLASS_THRESHOLD,
    deep_nesting_threshold: int = DEFAULT_DEEP_NESTING_THRESHOLD,
    too_many_parameters_threshold: int = DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD,
) -> list[dict[str, Any]]:
    """Detect code smells matching RepoPulse's CodeSmell DTO schema."""
    smells: list[dict[str, Any]] = []

    for m in methods:
        if m["loc"] > long_method_threshold:
            smells.append({
                "smellType": "LONG_METHOD",
                "className": m["className"],
                "methodName": m["name"],
                "lineNumber": m["lineNumber"],
                "actualValue": m["loc"],
                "threshold": long_method_threshold,
                "message": f"Method has {m['loc']} lines; threshold is {long_method_threshold}.",
            })
        if m["maxNestingDepth"] > deep_nesting_threshold:
            smells.append({
                "smellType": "DEEP_NESTING",
                "className": m["className"],
                "methodName": m["name"],
                "lineNumber": m["lineNumber"],
                "actualValue": m["maxNestingDepth"],
                "threshold": deep_nesting_threshold,
                "message": f"Method has maximum nesting depth of {m['maxNestingDepth']}; threshold is {deep_nesting_threshold}.",
            })
        if m["parameterCount"] > too_many_parameters_threshold:
            smells.append({
                "smellType": "TOO_MANY_PARAMETERS",
                "className": m["className"],
                "methodName": m["name"],
                "lineNumber": m["lineNumber"],
                "actualValue": m["parameterCount"],
                "threshold": too_many_parameters_threshold,
                "message": f"Method has {m['parameterCount']} parameters; threshold is {too_many_parameters_threshold}.",
            })

    for c in class_metrics:
        if c["loc"] > large_class_threshold:
            smells.append({
                "smellType": "LARGE_CLASS",
                "className": c["name"],
                "methodName": None,
                "lineNumber": 0,
                "actualValue": c["loc"],
                "threshold": large_class_threshold,
                "message": f"Class has {c['loc']} lines; threshold is {large_class_threshold}.",
            })

    # Empty / pass-only except blocks
    class_stack: list[str] = []
    func_stack: list[str] = []

    def visit_for_except(node: ast.AST) -> None:
        pushed_class = False
        pushed_func = False
        if isinstance(node, ast.ClassDef):
            class_stack.append(node.name)
            pushed_class = True
        elif isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            func_stack.append(node.name)
            pushed_func = True
        elif isinstance(node, ast.ExceptHandler) and is_empty_except(node):
            smells.append({
                "smellType": "EMPTY_CATCH",
                "className": class_stack[-1] if class_stack else module_name,
                "methodName": func_stack[-1] if func_stack else "<module>",
                "lineNumber": node.lineno,
                "actualValue": 0,
                "threshold": 0,
                "message": "Except block is empty.",
            })

        for child in ast.iter_child_nodes(node):
            visit_for_except(child)

        if pushed_func:
            func_stack.pop()
        if pushed_class:
            class_stack.pop()

    visit_for_except(tree)

    # Duplicate code within the file
    for i in range(len(methods)):
        first = methods[i]
        if not first["normalizedBody"]:
            continue
        for j in range(i + 1, len(methods)):
            second = methods[j]
            if first["normalizedBody"] == second["normalizedBody"]:
                smells.append({
                    "smellType": "DUPLICATE_CODE",
                    "className": first["className"],
                    "methodName": first["name"],
                    "lineNumber": first["lineNumber"],
                    "actualValue": first["loc"],
                    "threshold": second["loc"],
                    "message": f"Method has duplicate code with {second['className']}.{second['name']}.",
                })

    return smells


def extract_file_metrics(
    file_path: Path,
    repo_root: Path,
    known_symbols: set[str],
) -> dict[str, Any]:
    """Parse and extract AST/complexity metrics for a single Python file (Pass 1)."""
    try:
        source = file_path.read_text(encoding="utf-8")
        tree = ast.parse(source, filename=str(file_path))
    except (SyntaxError, UnicodeDecodeError, OSError) as exc:
        return {
            "tree": None,
            "module_name": "",
            "result": {
                "file": str(file_path),
                "loc": 0,
                "classes": [],
                "methods": [],
                "classMetrics": [],
                "codeSmells": [],
                "error": str(exc),
            },
        }

    module_name, package_name = path_to_module_and_package(file_path, repo_root)
    file_loc = len(source.splitlines())
    cc_map = radon_complexity_map(source)
    dependencies = extract_internal_dependencies(tree, module_name, known_symbols)

    classes: list[str] = []
    methods: list[dict[str, Any]] = []
    class_metrics: list[dict[str, Any]] = []

    top_level_funcs: list[ast.FunctionDef | ast.AsyncFunctionDef] = []
    class_nodes: list[ast.ClassDef] = []

    for node in tree.body:
        if isinstance(node, ast.ClassDef):
            class_nodes.append(node)
        elif isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            top_level_funcs.append(node)

    for cls_node in class_nodes:
        classes.append(cls_node.name)
        cls_methods = [
            item
            for item in cls_node.body
            if isinstance(item, (ast.FunctionDef, ast.AsyncFunctionDef))
        ]
        for m in cls_methods:
            methods.append(build_method_analysis(m, cls_node.name, True, cc_map))

        field_count, shared_pairs, total_pairs, cohesion = compute_class_cohesion(cls_node)
        cls_loc = max(1, (cls_node.end_lineno or cls_node.lineno) - cls_node.lineno + 1)
        class_metrics.append({
            "name": cls_node.name,
            "packageName": package_name,
            "loc": cls_loc,
            "methodCount": len(cls_methods),
            "fieldCount": field_count,
            "dependencyCount": len(dependencies),
            "dependencies": dependencies,
            "sharedFieldPairs": shared_pairs,
            "totalMethodPairs": total_pairs,
            "cohesion": cohesion,
        })

    for fn in top_level_funcs:
        methods.append(build_method_analysis(fn, module_name, False, cc_map))

    # If the file has no classes (functional/script module), represent the module
    # in classMetrics so dependency graphs and architecture metrics still include it.
    if not class_nodes and (top_level_funcs or dependencies or file_loc > 0):
        class_metrics.append({
            "name": module_name,
            "packageName": package_name,
            "loc": file_loc,
            "methodCount": len(top_level_funcs),
            "fieldCount": 0,
            "dependencyCount": len(dependencies),
            "dependencies": dependencies,
            "sharedFieldPairs": 0,
            "totalMethodPairs": 0,
            "cohesion": 1.0,
        })

    return {
        "tree": tree,
        "module_name": module_name,
        "result": {
            "file": str(file_path),
            "loc": file_loc,
            "classes": classes,
            "methods": methods,
            "classMetrics": class_metrics,
            "codeSmells": [],
            "error": None,
        },
    }


def analyze_file(
    file_path: Path,
    repo_root: Path,
    known_symbols: set[str],
    long_method_threshold: int = DEFAULT_LONG_METHOD_THRESHOLD,
    large_class_threshold: int = DEFAULT_LARGE_CLASS_THRESHOLD,
    deep_nesting_threshold: int = DEFAULT_DEEP_NESTING_THRESHOLD,
    too_many_parameters_threshold: int = DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD,
) -> dict[str, Any]:
    """Analyze a single Python file and return a dict matching JavaFileAnalysis."""
    extracted = extract_file_metrics(file_path, repo_root, known_symbols)
    result = extracted["result"]
    if extracted["tree"] is not None:
        result["codeSmells"] = detect_smells(
            extracted["tree"],
            result["methods"],
            result["classMetrics"],
            extracted["module_name"],
            long_method_threshold=long_method_threshold,
            large_class_threshold=large_class_threshold,
            deep_nesting_threshold=deep_nesting_threshold,
            too_many_parameters_threshold=too_many_parameters_threshold,
        )
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description="Analyze Python files for RepoPulse.")
    parser.add_argument("repo_root", help="Path to the cloned repository root.")
    parser.add_argument(
        "--files",
        nargs="*",
        default=None,
        help="Optional subset of Python file paths to analyze (for incremental PR analysis).",
    )
    parser.add_argument(
        "--long-method-threshold",
        type=int,
        default=None,
        help="Optional override for LONG_METHOD LOC threshold.",
    )
    parser.add_argument(
        "--large-class-threshold",
        type=int,
        default=None,
        help="Optional override for LARGE_CLASS LOC threshold.",
    )
    parser.add_argument(
        "--deep-nesting-threshold",
        type=int,
        default=DEFAULT_DEEP_NESTING_THRESHOLD,
        help="Override for DEEP_NESTING threshold.",
    )
    parser.add_argument(
        "--too-many-parameters-threshold",
        type=int,
        default=DEFAULT_TOO_MANY_PARAMETERS_THRESHOLD,
        help="Override for TOO_MANY_PARAMETERS threshold.",
    )
    args = parser.parse_args()

    repo_root = Path(args.repo_root).resolve()
    if not repo_root.is_dir():
        print(f"Repository root does not exist: {repo_root}", file=sys.stderr)
        return 1

    all_py_files = find_python_files(repo_root)
    _, known_symbols = build_repo_symbol_index(all_py_files, repo_root)

    if args.files:
        target_files = [Path(f).resolve() for f in args.files]
    else:
        target_files = all_py_files

    extracted_files = [extract_file_metrics(f, repo_root, known_symbols) for f in target_files]
    adaptive_long_method, adaptive_large_class = calculate_adaptive_thresholds(extracted_files)

    long_method_threshold = (
        args.long_method_threshold
        if args.long_method_threshold is not None
        else adaptive_long_method
    )
    large_class_threshold = (
        args.large_class_threshold
        if args.large_class_threshold is not None
        else adaptive_large_class
    )

    results: list[dict[str, Any]] = []
    for item in extracted_files:
        res = item["result"]
        if item["tree"] is not None:
            res["codeSmells"] = detect_smells(
                item["tree"],
                res["methods"],
                res["classMetrics"],
                item["module_name"],
                long_method_threshold=long_method_threshold,
                large_class_threshold=large_class_threshold,
                deep_nesting_threshold=args.deep_nesting_threshold,
                too_many_parameters_threshold=args.too_many_parameters_threshold,
            )
        results.append(res)

    print(json.dumps(results))
    return 0


if __name__ == "__main__":
    sys.exit(main())
