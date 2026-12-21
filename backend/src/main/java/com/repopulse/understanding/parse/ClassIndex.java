package com.repopulse.understanding.parse;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.ConstructorDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class ClassIndex {

    private static final Logger logger = LoggerFactory.getLogger(ClassIndex.class);

    private static final Set<String> SPRING_DATA_REPOS = Set.of(
            "JpaRepository",
            "CrudRepository",
            "PagingAndSortingRepository",
            "ListCrudRepository",
            "ListPagingAndSortingRepository",
            "Repository"
    );

    private final Map<String, ClassInfo> byFqn = new LinkedHashMap<>();
    private final Map<String, List<ClassInfo>> bySimpleName = new HashMap<>();
    private final List<String> parseErrorFiles = new ArrayList<>();
    private int filesParsed;

    public void index(Path repoRoot, List<Path> javaFiles, JavaParser parser) {
        for (Path file : javaFiles) {
            String relPath = SourceRootDiscovery.toRelativeUnixPath(repoRoot, file);
            try {
                String source = Files.readString(file, StandardCharsets.UTF_8);
                ParseResult<CompilationUnit> result = parser.parse(source);
                if (!result.isSuccessful() || result.getResult().isEmpty()) {
                    logger.warn("Failed to parse Java file: {}", relPath);
                    parseErrorFiles.add(relPath);
                    continue;
                }
                filesParsed++;
                CompilationUnit cu = result.getResult().get();
                String packageName = cu.getPackageDeclaration()
                        .map(p -> p.getName().asString())
                        .orElse("");

                for (TypeDeclaration<?> type : cu.findAll(TypeDeclaration.class)) {
                    if (type instanceof ClassOrInterfaceDeclaration cid && cid.isLocalClassDeclaration()) {
                        continue;
                    }
                    ClassInfo info = extractType(type, packageName, relPath);
                    if (info != null) {
                        byFqn.put(info.getFqn(), info);
                        bySimpleName.computeIfAbsent(info.getSimpleName(), k -> new ArrayList<>()).add(info);
                    }
                }
            } catch (IOException | RuntimeException ex) {
                logger.warn("Error parsing Java file {}: {}", relPath, ex.getMessage());
                parseErrorFiles.add(relPath);
            }
        }
    }

    private ClassInfo extractType(TypeDeclaration<?> type, String packageName, String relPath) {
        String fqn = type.getFullyQualifiedName().orElse(
                packageName.isEmpty() ? type.getNameAsString() : packageName + "." + type.getNameAsString()
        );
        String simpleName = extractSimpleName(fqn, packageName, type.getNameAsString());

        ClassInfo.Kind kind;
        boolean isAbstract = false;
        List<String> extendsRaw = new ArrayList<>();
        List<String> implementsRaw = new ArrayList<>();
        List<String> resolvedSupers = new ArrayList<>();
        String springDataEntityType = null;

        if (type instanceof ClassOrInterfaceDeclaration cid) {
            kind = cid.isInterface() ? ClassInfo.Kind.INTERFACE : ClassInfo.Kind.CLASS;
            isAbstract = cid.isAbstract();
            for (ClassOrInterfaceType ext : cid.getExtendedTypes()) {
                extendsRaw.add(ext.getNameAsString());
                resolvedSupers.add(tryResolveTypeName(ext));
                if (cid.isInterface() && SPRING_DATA_REPOS.contains(ext.getNameAsString())) {
                    springDataEntityType = ext.getTypeArguments()
                            .filter(args -> !args.isEmpty())
                            .map(args -> stripGenerics(args.get(0).asString()))
                            .orElse(null);
                }
            }
            for (ClassOrInterfaceType impl : cid.getImplementedTypes()) {
                implementsRaw.add(impl.getNameAsString());
                resolvedSupers.add(tryResolveTypeName(impl));
            }
        } else if (type instanceof EnumDeclaration ed) {
            kind = ClassInfo.Kind.ENUM;
            for (ClassOrInterfaceType impl : ed.getImplementedTypes()) {
                implementsRaw.add(impl.getNameAsString());
                resolvedSupers.add(tryResolveTypeName(impl));
            }
        } else if (type instanceof RecordDeclaration rd) {
            kind = ClassInfo.Kind.RECORD;
            for (ClassOrInterfaceType impl : rd.getImplementedTypes()) {
                implementsRaw.add(impl.getNameAsString());
                resolvedSupers.add(tryResolveTypeName(impl));
            }
        } else {
            return null;
        }

        Set<String> annotations = extractAnnotationNames(type.getAnnotations());
        List<String> classRequestMappings = type.getAnnotationByName("RequestMapping")
                .map(this::extractMappingPaths)
                .orElse(List.of());
        Map<String, String> staticConstants = new LinkedHashMap<>();
        for (FieldDeclaration fd : type.getFields()) {
            if (fd.isStatic() && fd.isFinal()) {
                fd.getVariables().forEach(v -> v.getInitializer().ifPresent(init -> {
                    if (init.isStringLiteralExpr()) {
                        staticConstants.put(v.getNameAsString(), init.asStringLiteralExpr().asString());
                    }
                }));
            }
        }
        String tableName = type.getAnnotationByName("Table")
                .filter(com.github.javaparser.ast.expr.AnnotationExpr::isNormalAnnotationExpr)
                .flatMap(a -> a.asNormalAnnotationExpr().getPairs().stream()
                        .filter(p -> "name".equals(p.getNameAsString()))
                        .map(p -> p.getValue().isStringLiteralExpr()
                                ? p.getValue().asStringLiteralExpr().asString()
                                : null)
                        .filter(Objects::nonNull)
                        .filter(s -> !s.isBlank())
                        .findFirst())
                .orElse(null);
        List<ClassInfo.FieldInfo> fields = new ArrayList<>();
        for (FieldDeclaration fd : type.getFields()) {
            Set<String> fieldAnnots = extractAnnotationNames(fd.getAnnotations());
            String typeName = stripGenerics(fd.getElementType().asString());
            boolean isFinal = fd.isFinal();
            boolean isStatic = fd.isStatic();
            fd.getVariables().forEach(var ->
                    fields.add(new ClassInfo.FieldInfo(var.getNameAsString(), typeName, fieldAnnots, isFinal, isStatic))
            );
        }

        List<ClassInfo.ConstructorInfo> constructors = new ArrayList<>();
        for (ConstructorDeclaration cd : type.getConstructors()) {
            List<String> paramTypes = cd.getParameters().stream()
                    .map(p -> p.getType().asString())
                    .toList();
            constructors.add(new ClassInfo.ConstructorInfo(paramTypes));
        }
        if (type instanceof RecordDeclaration rd) {
            List<String> recordParams = rd.getParameters().stream()
                    .map(p -> p.getType().asString())
                    .toList();
            if (!recordParams.isEmpty()) {
                constructors.add(new ClassInfo.ConstructorInfo(recordParams));
            }
        }

        List<ClassInfo.MethodInfo> methods = new ArrayList<>();
        for (MethodDeclaration md : type.getMethods()) {
            methods.add(new ClassInfo.MethodInfo(
                    md.getNameAsString(),
                    md.getParameters().size(),
                    extractAnnotationNames(md.getAnnotations()),
                    md
            ));
        }

        ClassInfo info = new ClassInfo(
                fqn,
                simpleName,
                packageName,
                relPath,
                kind,
                isAbstract,
                annotations,
                extendsRaw,
                implementsRaw,
                springDataEntityType,
                tableName,
                classRequestMappings,
                staticConstants,
                fields,
                constructors,
                methods
        );
        info.getResolvedSuperTypes().addAll(resolvedSupers);
        return info;
    }

    private String extractSimpleName(String fqn, String packageName, String fallback) {
        if (!packageName.isEmpty() && fqn.startsWith(packageName + ".")) {
            return fqn.substring(packageName.length() + 1);
        }
        return fallback;
    }

    private Set<String> extractAnnotationNames(List<AnnotationExpr> annotations) {
        Set<String> names = new LinkedHashSet<>();
        for (AnnotationExpr a : annotations) {
            names.add(a.getName().getIdentifier());
        }
        return names;
    }

    private String tryResolveTypeName(ClassOrInterfaceType type) {
        try {
            return type.resolve().asReferenceType().getQualifiedName();
        } catch (RuntimeException ex) {
            return type.getNameAsString();
        }
    }

    private static String stripGenerics(String typeName) {
        int idx = typeName.indexOf('<');
        return idx > 0 ? typeName.substring(0, idx).trim() : typeName.trim();
    }

    private List<String> extractMappingPaths(AnnotationExpr annot) {
        List<String> paths = new ArrayList<>();
        if (annot.isSingleMemberAnnotationExpr()) {
            collectStrings(annot.asSingleMemberAnnotationExpr().getMemberValue(), paths);
        } else if (annot.isNormalAnnotationExpr()) {
            annot.asNormalAnnotationExpr().getPairs().forEach(pair -> {
                if ("value".equals(pair.getNameAsString()) || "path".equals(pair.getNameAsString())) {
                    collectStrings(pair.getValue(), paths);
                }
            });
        }
        return paths;
    }

    private void collectStrings(com.github.javaparser.ast.expr.Expression expr, List<String> out) {
        if (expr.isStringLiteralExpr()) {
            out.add(expr.asStringLiteralExpr().asString());
        } else if (expr.isArrayInitializerExpr()) {
            expr.asArrayInitializerExpr().getValues().forEach(v -> {
                if (v.isStringLiteralExpr()) {
                    out.add(v.asStringLiteralExpr().asString());
                }
            });
        }
    }

    public Collection<ClassInfo> allClasses() {
        return byFqn.values();
    }

    public Optional<ClassInfo> findByFqn(String fqn) {
        return Optional.ofNullable(byFqn.get(fqn));
    }

    public Optional<ClassInfo> findUniqueBySimpleName(String simpleName) {
        List<ClassInfo> matches = bySimpleName.get(simpleName);
        if (matches != null && matches.size() == 1) {
            return Optional.of(matches.get(0));
        }
        return Optional.empty();
    }

    public int getFilesParsed() {
        return filesParsed;
    }

    public int getParseErrors() {
        return parseErrorFiles.size();
    }

    public List<String> getParseErrorFiles() {
        return parseErrorFiles;
    }
}
