package com.repopulse.understanding.extract;

import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.repopulse.understanding.graph.Layer;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;

import java.util.*;

public class TableResolver {

    public record TableMapping(
            String repositoryFqn,
            String tableName,
            List<MethodTableEdge> methodEdges
    ) {}

    public record MethodTableEdge(
            String methodFqn,
            String methodSimpleName,
            boolean synthetic,
            String label
    ) {}

    private static final Set<String> WRITE_PREFIXES = Set.of(
            "save", "delete", "insert", "update", "remove", "persist", "flush"
    );

    private static final Set<String> READ_PREFIXES = Set.of(
            "find", "get", "read", "query", "search", "exists", "count", "load", "fetch", "stream"
    );

    public Map<String, String> resolveRepositoryTables(
            ClassIndex index,
            LayerClassifier layerClassifier) {

        Map<String, String> repoToTable = new LinkedHashMap<>();

        for (ClassInfo repo : index.allClasses()) {
            if (repo.getLayer() != Layer.REPOSITORY || !layerClassifier.isSpringDataRepository(repo)) {
                continue;
            }
            String entityType = repo.getSpringDataEntityType();
            if (entityType == null || entityType.isBlank()) {
                continue;
            }

            Optional<ClassInfo> entityOpt = resolveEntityClass(entityType, repo.getPackageName(), index);
            if (entityOpt.isEmpty()) {
                continue;
            }
            ClassInfo entity = entityOpt.get();
            if (entity.getLayer() != Layer.ENTITY) {
                continue;
            }

            String tableName = extractTableName(entity).toLowerCase(Locale.ROOT);
            repoToTable.put(repo.getFqn(), tableName);
        }

        return repoToTable;
    }

    public static String classifyAccessLabel(String methodName, Set<String> annotations) {
        if (annotations != null && annotations.contains("Modifying")) {
            return "WRITE";
        }
        String lower = methodName.toLowerCase(Locale.ROOT);
        for (String prefix : WRITE_PREFIXES) {
            if (lower.startsWith(prefix)) {
                return "WRITE";
            }
        }
        for (String prefix : READ_PREFIXES) {
            if (lower.startsWith(prefix)) {
                return "READ";
            }
        }
        if (annotations != null && annotations.contains("Query")) {
            return "READ";
        }
        return "UNKNOWN";
    }

    private Optional<ClassInfo> resolveEntityClass(String typeName, String repoPackage, ClassIndex index) {
        Optional<ClassInfo> byFqn = index.findByFqn(typeName);
        if (byFqn.isPresent()) {
            return byFqn;
        }
        if (repoPackage != null && !repoPackage.isEmpty() && !typeName.contains(".")) {
            Optional<ClassInfo> samePkg = index.findByFqn(repoPackage + "." + typeName);
            if (samePkg.isPresent()) {
                return samePkg;
            }
        }
        String simple = typeName.contains(".") ? typeName.substring(typeName.lastIndexOf('.') + 1) : typeName;
        return index.findUniqueBySimpleName(simple);
    }

    private String extractTableName(ClassInfo entity) {
        if (entity.getTableName() != null && !entity.getTableName().isBlank()) {
            return entity.getTableName();
        }
        return toSnakeCase(entity.getSimpleName());
    }

    public static String toSnakeCase(String camelCase) {
        if (camelCase == null || camelCase.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < camelCase.length(); i++) {
            char c = camelCase.charAt(i);
            if (Character.isUpperCase(c) && i > 0) {
                sb.append('_');
            }
            sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }
}
