package com.repopulse.understanding.extract;

import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;

import java.util.*;

/**
 * Collapses single-implementation non-repository interfaces so references redirect
 * directly to the sole implementation class (Section 3.9).
 */
public class InterfaceCollapser {

    public record CollapseResult(
            Map<String, String> interfaceToImplFqn,
            Set<String> collapsedInterfaceFqns
    ) {
        public String resolveFqn(String fqn) {
            return interfaceToImplFqn.getOrDefault(fqn, fqn);
        }
    }

    public CollapseResult collapse(ClassIndex index, LayerClassifier layerClassifier) {
        Map<String, List<ClassInfo>> interfaceImplementations = new HashMap<>();

        for (ClassInfo info : index.allClasses()) {
            if (info.getKind() == ClassInfo.Kind.INTERFACE && !layerClassifier.isSpringDataRepository(info)) {
                interfaceImplementations.putIfAbsent(info.getFqn(), new ArrayList<>());
            }
        }

        for (ClassInfo candidate : index.allClasses()) {
            if (candidate.getKind() == ClassInfo.Kind.INTERFACE) {
                continue;
            }
            Set<String> implementedFqns = new LinkedHashSet<>();
            for (String resolved : candidate.getResolvedSuperTypes()) {
                if (interfaceImplementations.containsKey(resolved)) {
                    implementedFqns.add(resolved);
                }
            }
            for (String raw : candidate.getImplementsRawTypes()) {
                index.findUniqueBySimpleName(raw)
                        .filter(ci -> interfaceImplementations.containsKey(ci.getFqn()))
                        .ifPresent(ci -> implementedFqns.add(ci.getFqn()));
            }
            for (String ifaceFqn : implementedFqns) {
                interfaceImplementations.get(ifaceFqn).add(candidate);
            }
        }

        Map<String, String> redirects = new HashMap<>();
        Set<String> collapsed = new HashSet<>();

        for (Map.Entry<String, List<ClassInfo>> entry : interfaceImplementations.entrySet()) {
            if (entry.getValue().size() == 1) {
                String ifaceFqn = entry.getKey();
                String implFqn = entry.getValue().get(0).getFqn();
                redirects.put(ifaceFqn, implFqn);
                collapsed.add(ifaceFqn);
            }
        }

        return new CollapseResult(redirects, collapsed);
    }
}
