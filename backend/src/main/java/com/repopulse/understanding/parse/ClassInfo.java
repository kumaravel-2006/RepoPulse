package com.repopulse.understanding.parse;

import com.github.javaparser.ast.body.CallableDeclaration;
import com.repopulse.understanding.graph.Layer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ClassInfo {

    public enum Kind {
        CLASS, INTERFACE, ENUM, RECORD
    }

    public record FieldInfo(
            String name,
            String declaredType,
            Set<String> annotations,
            boolean isFinal,
            boolean isStatic
    ) {}

    public record ConstructorInfo(
            List<String> parameterTypes
    ) {}

    public record MethodInfo(
            String name,
            int paramCount,
            Set<String> annotations,
            CallableDeclaration<?> astNode
    ) {}

    private final String fqn;
    private final String simpleName;
    private final String packageName;
    private final String filePath;
    private final Kind kind;
    private final boolean isAbstract;
    private final Set<String> annotations;
    private final List<String> extendsRawTypes;
    private final List<String> implementsRawTypes;
    private final List<String> resolvedSuperTypes = new ArrayList<>();
    private final String springDataEntityType;
    private final String tableName;
    private final List<String> requestMappingPaths;
    private final Map<String, String> staticStringConstants;
    private final List<FieldInfo> fields;
    private final List<ConstructorInfo> constructors;
    private final List<MethodInfo> methods;

    private Layer layer;
    private String module;

    public ClassInfo(
            String fqn,
            String simpleName,
            String packageName,
            String filePath,
            Kind kind,
            boolean isAbstract,
            Set<String> annotations,
            List<String> extendsRawTypes,
            List<String> implementsRawTypes,
            String springDataEntityType,
            String tableName,
            List<String> requestMappingPaths,
            Map<String, String> staticStringConstants,
            List<FieldInfo> fields,
            List<ConstructorInfo> constructors,
            List<MethodInfo> methods) {
        this.fqn = fqn;
        this.simpleName = simpleName;
        this.packageName = packageName;
        this.filePath = filePath;
        this.kind = kind;
        this.isAbstract = isAbstract;
        this.annotations = annotations;
        this.extendsRawTypes = extendsRawTypes;
        this.implementsRawTypes = implementsRawTypes;
        this.springDataEntityType = springDataEntityType;
        this.tableName = tableName;
        this.requestMappingPaths = requestMappingPaths;
        this.staticStringConstants = staticStringConstants;
        this.fields = fields;
        this.constructors = constructors;
        this.methods = methods;
    }

    public String getFqn() {
        return fqn;
    }

    public String getSimpleName() {
        return simpleName;
    }

    public String getPackageName() {
        return packageName;
    }

    public String getFilePath() {
        return filePath;
    }

    public Kind getKind() {
        return kind;
    }

    public boolean isAbstract() {
        return isAbstract;
    }

    public Set<String> getAnnotations() {
        return annotations;
    }

    public List<String> getExtendsRawTypes() {
        return extendsRawTypes;
    }

    public List<String> getImplementsRawTypes() {
        return implementsRawTypes;
    }

    public List<String> getResolvedSuperTypes() {
        return resolvedSuperTypes;
    }

    public String getSpringDataEntityType() {
        return springDataEntityType;
    }

    public String getTableName() {
        return tableName;
    }

    public List<String> getRequestMappingPaths() {
        return requestMappingPaths;
    }

    public Map<String, String> getStaticStringConstants() {
        return staticStringConstants;
    }

    public List<FieldInfo> getFields() {
        return fields;
    }

    public List<ConstructorInfo> getConstructors() {
        return constructors;
    }

    public List<MethodInfo> getMethods() {
        return methods;
    }

    public Layer getLayer() {
        return layer;
    }

    public void setLayer(Layer layer) {
        this.layer = layer;
    }

    public String getModule() {
        return module;
    }

    public void setModule(String module) {
        this.module = module;
    }
}
