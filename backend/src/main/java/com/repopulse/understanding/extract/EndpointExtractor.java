package com.repopulse.understanding.extract;

import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.*;
import com.repopulse.understanding.graph.Layer;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;

import java.util.*;

public class EndpointExtractor {

    public record ExtractedEndpoint(
            String httpMethod,
            String httpPath,
            String ownerFqn,
            String methodName,
            int paramCount,
            String methodFqn,
            String endpointFqn
    ) {}

    private static final Map<String, String> MAPPING_VERBS = Map.of(
            "GetMapping", "GET",
            "PostMapping", "POST",
            "PutMapping", "PUT",
            "DeleteMapping", "DELETE",
            "PatchMapping", "PATCH"
    );

    public List<ExtractedEndpoint> extract(ClassIndex index, InterfaceCollapser.CollapseResult collapseResult) {
        List<ExtractedEndpoint> endpoints = new ArrayList<>();

        for (ClassInfo info : index.allClasses()) {
            if (collapseResult.collapsedInterfaceFqns().contains(info.getFqn())) {
                continue;
            }
            if (info.getLayer() != Layer.CONTROLLER) {
                continue;
            }

            List<String> classPaths = extractClassPaths(info);
            if (classPaths.isEmpty()) {
                classPaths = List.of("");
            }

            for (ClassInfo.MethodInfo method : info.getMethods()) {
                if (!(method.astNode() instanceof MethodDeclaration md)) {
                    continue;
                }
                for (AnnotationExpr annot : md.getAnnotations()) {
                    String annotName = annot.getName().getIdentifier();
                    String verb = MAPPING_VERBS.get(annotName);
                    boolean isRequestMapping = "RequestMapping".equals(annotName);
                    if (verb == null && !isRequestMapping) {
                        continue;
                    }

                    List<String> verbs = isRequestMapping
                            ? extractRequestMappingVerbs(annot)
                            : List.of(verb);
                    List<String> methodPaths = extractAnnotationPaths(annot);
                    if (methodPaths.isEmpty()) {
                        methodPaths = List.of("");
                    }

                    String methodFqn = info.getFqn() + "#" + method.name() + "(" + method.paramCount() + ")";
                    for (String cp : classPaths) {
                        for (String mp : methodPaths) {
                            String fullPath = joinPaths(cp, mp);
                            for (String v : verbs) {
                                String endpointFqn = v + " " + fullPath + "@" + methodFqn;
                                endpoints.add(new ExtractedEndpoint(
                                        v,
                                        fullPath,
                                        info.getFqn(),
                                        method.name(),
                                        method.paramCount(),
                                        methodFqn,
                                        endpointFqn
                                ));
                            }
                        }
                    }
                }
            }
        }

        return endpoints;
    }

    private List<String> extractClassPaths(ClassInfo info) {
        return info.getRequestMappingPaths() != null ? info.getRequestMappingPaths() : List.of();
    }

    private List<String> extractAnnotationPaths(AnnotationExpr annot) {
        if (annot instanceof SingleMemberAnnotationExpr sm) {
            return extractStringValues(sm.getMemberValue());
        }
        if (annot instanceof NormalAnnotationExpr nm) {
            for (MemberValuePair pair : nm.getPairs()) {
                String name = pair.getNameAsString();
                if ("value".equals(name) || "path".equals(name)) {
                    return extractStringValues(pair.getValue());
                }
            }
        }
        return List.of();
    }

    private List<String> extractRequestMappingVerbs(AnnotationExpr annot) {
        if (annot instanceof NormalAnnotationExpr nm) {
            for (MemberValuePair pair : nm.getPairs()) {
                if ("method".equals(pair.getNameAsString())) {
                    List<String> verbs = new ArrayList<>();
                    Expression expr = pair.getValue();
                    if (expr instanceof ArrayInitializerExpr arr) {
                        for (Expression item : arr.getValues()) {
                            String v = parseRequestMethod(item);
                            if (v != null) verbs.add(v);
                        }
                    } else {
                        String v = parseRequestMethod(expr);
                        if (v != null) verbs.add(v);
                    }
                    if (!verbs.isEmpty()) {
                        return verbs;
                    }
                }
            }
        }
        return List.of("ANY");
    }

    private String parseRequestMethod(Expression expr) {
        String text = expr.toString();
        int dot = text.lastIndexOf('.');
        String val = dot >= 0 ? text.substring(dot + 1) : text;
        val = val.trim().toUpperCase();
        return Set.of("GET", "POST", "PUT", "DELETE", "PATCH", "HEAD", "OPTIONS").contains(val) ? val : null;
    }

    private List<String> extractStringValues(Expression expr) {
        List<String> values = new ArrayList<>();
        if (expr instanceof StringLiteralExpr sle) {
            values.add(sle.asString());
        } else if (expr instanceof ArrayInitializerExpr arr) {
            for (Expression item : arr.getValues()) {
                if (item instanceof StringLiteralExpr sle) {
                    values.add(sle.asString());
                }
            }
        }
        return values;
    }

    public static String joinPaths(String classPath, String methodPath) {
        String cp = stripSlashes(classPath);
        String mp = stripSlashes(methodPath);
        if (cp.isEmpty() && mp.isEmpty()) {
            return "/";
        }
        if (cp.isEmpty()) {
            return "/" + mp;
        }
        if (mp.isEmpty()) {
            return "/" + cp;
        }
        return "/" + cp + "/" + mp;
    }

    private static String stripSlashes(String s) {
        if (s == null) return "";
        String trimmed = s.trim();
        while (trimmed.startsWith("/")) trimmed = trimmed.substring(1);
        while (trimmed.endsWith("/")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        return trimmed;
    }
}
