package com.repopulse.understanding.extract;

import com.repopulse.understanding.graph.Layer;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;

import java.util.List;
import java.util.Set;

public class LayerClassifier {

    private static final Set<String> SPRING_DATA_REPOS = Set.of(
            "JpaRepository",
            "CrudRepository",
            "PagingAndSortingRepository",
            "ListCrudRepository",
            "ListPagingAndSortingRepository",
            "Repository"
    );

    public void classifyAll(ClassIndex index) {
        for (ClassInfo info : index.allClasses()) {
            info.setLayer(classify(info));
        }
    }

    public Layer classify(ClassInfo info) {
        Set<String> annotations = info.getAnnotations();

        // 1. @RestController or @Controller
        if (annotations.contains("RestController") || annotations.contains("Controller")) {
            return Layer.CONTROLLER;
        }

        // 2. @Repository or interface extending Spring Data repository
        if (annotations.contains("Repository") || isSpringDataRepository(info)) {
            return Layer.REPOSITORY;
        }

        // 3. @Service
        if (annotations.contains("Service")) {
            return Layer.SERVICE;
        }

        // 4. @Entity, @Embeddable, @MappedSuperclass
        if (annotations.contains("Entity")
                || annotations.contains("Embeddable")
                || annotations.contains("MappedSuperclass")) {
            return Layer.ENTITY;
        }

        // 5. @Configuration, @SpringBootApplication, @ConfigurationProperties, or @Enable*
        if (annotations.contains("Configuration")
                || annotations.contains("SpringBootApplication")
                || annotations.contains("ConfigurationProperties")
                || annotations.stream().anyMatch(a -> a.startsWith("Enable"))) {
            return Layer.CONFIG;
        }

        // 6. @Component or @Named -> apply name-suffix rule (7); if no suffix matches, COMPONENT
        if (annotations.contains("Component") || annotations.contains("Named")) {
            Layer bySuffix = matchNameSuffix(info.getSimpleName());
            return bySuffix != null ? bySuffix : Layer.COMPONENT;
        }

        // 7. Name suffix (case-sensitive)
        Layer bySuffix = matchNameSuffix(info.getSimpleName());
        if (bySuffix != null) {
            return bySuffix;
        }

        // 8. Package segment match (lowercase)
        Layer byPackage = matchPackageSegment(info.getPackageName());
        if (byPackage != null) {
            return byPackage;
        }

        // 9. Anything else
        return Layer.OTHER;
    }

    public boolean isSpringDataRepository(ClassInfo info) {
        if (info.getKind() != ClassInfo.Kind.INTERFACE) {
            return false;
        }
        return info.getExtendsRawTypes().stream().anyMatch(SPRING_DATA_REPOS::contains);
    }

    private Layer matchNameSuffix(String simpleName) {
        if (simpleName.endsWith("Controller")) {
            return Layer.CONTROLLER;
        }
        if (simpleName.endsWith("Service") || simpleName.endsWith("ServiceImpl")) {
            return Layer.SERVICE;
        }
        if (simpleName.endsWith("Repository")
                || simpleName.endsWith("Repo")
                || simpleName.endsWith("Dao")
                || simpleName.endsWith("DAO")) {
            return Layer.REPOSITORY;
        }
        if (simpleName.endsWith("Dto")
                || simpleName.endsWith("DTO")
                || simpleName.endsWith("Request")
                || simpleName.endsWith("Response")
                || simpleName.endsWith("Payload")
                || simpleName.endsWith("Vo")
                || simpleName.endsWith("VO")) {
            return Layer.DTO;
        }
        if (simpleName.endsWith("Config")
                || simpleName.endsWith("Configuration")
                || simpleName.endsWith("Properties")) {
            return Layer.CONFIG;
        }
        if (simpleName.endsWith("Util")
                || simpleName.endsWith("Utils")
                || simpleName.endsWith("Helper")
                || simpleName.endsWith("Constants")) {
            return Layer.UTIL;
        }
        return null;
    }

    private Layer matchPackageSegment(String packageName) {
        if (packageName == null || packageName.isEmpty()) {
            return null;
        }
        List<String> segments = List.of(packageName.toLowerCase().split("\\."));
        for (String seg : segments) {
            switch (seg) {
                case "controller", "controllers", "web", "rest" -> { return Layer.CONTROLLER; }
                case "service", "services" -> { return Layer.SERVICE; }
                case "repository", "repositories", "dao" -> { return Layer.REPOSITORY; }
                case "entity", "entities", "model", "models", "domain" -> { return Layer.ENTITY; }
                case "dto", "dtos" -> { return Layer.DTO; }
                case "config", "configuration" -> { return Layer.CONFIG; }
                case "util", "utils" -> { return Layer.UTIL; }
                default -> { }
            }
        }
        return null;
    }
}
