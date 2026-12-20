package com.repopulse.understanding.extract;

import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class ModuleResolver {

    private static final Set<String> LAYER_WORDS = Set.of(
            "controller", "controllers", "web", "rest", "api",
            "service", "services", "impl",
            "repository", "repositories", "repo", "dao",
            "model", "models", "entity", "entities", "domain",
            "dto", "dtos",
            "config", "configuration",
            "util", "utils", "common"
    );

    public void resolveAll(ClassIndex index) {
        List<String[]> splitPackages = new ArrayList<>();
        for (ClassInfo info : index.allClasses()) {
            String pkg = info.getPackageName();
            if (pkg != null && !pkg.isEmpty()) {
                splitPackages.add(pkg.split("\\."));
            }
        }

        int prefixLen = computeLongestCommonPrefixLength(splitPackages);

        for (ClassInfo info : index.allClasses()) {
            info.setModule(deriveModule(info.getPackageName(), prefixLen));
        }
    }

    private int computeLongestCommonPrefixLength(List<String[]> packages) {
        if (packages.isEmpty()) {
            return 0;
        }
        String[] first = packages.get(0);
        int common = first.length;
        for (int i = 1; i < packages.size(); i++) {
            String[] curr = packages.get(i);
            common = Math.min(common, curr.length);
            for (int j = 0; j < common; j++) {
                if (!first[j].equals(curr[j])) {
                    common = j;
                    break;
                }
            }
        }
        return common;
    }

    private String deriveModule(String packageName, int prefixLen) {
        if (packageName == null || packageName.isEmpty()) {
            return "core";
        }
        String[] segments = packageName.split("\\.");
        for (int i = prefixLen; i < segments.length; i++) {
            String seg = segments[i];
            if (!LAYER_WORDS.contains(seg.toLowerCase())) {
                return seg;
            }
        }
        return "core";
    }
}
