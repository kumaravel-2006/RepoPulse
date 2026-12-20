package com.repopulse.understanding.graph;

import com.repopulse.dto.AnalysisDetails;
import com.repopulse.dto.CodeSmell;
import com.repopulse.dto.HotspotAnalysis;
import com.repopulse.entity.Analysis;
import com.repopulse.entity.RiskLevel;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Attaches per-class risk scores and levels from existing Analysis details
 * using file path (hotspots) and class name (code smells) as keys.
 */
public class RiskAttacher {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    public void attachRisk(Analysis analysis, List<CodeNode> classNodes) {
        if (analysis == null || analysis.getDetailsJson() == null || analysis.getDetailsJson().isBlank()) {
            return;
        }
        AnalysisDetails details;
        try {
            details = JSON_MAPPER.readValue(analysis.getDetailsJson(), AnalysisDetails.class);
        } catch (RuntimeException ex) {
            return;
        }
        if (details == null) {
            return;
        }

        Map<String, HotspotAnalysis> hotspotByFile = new HashMap<>();
        if (details.hotspots() != null) {
            for (HotspotAnalysis h : details.hotspots()) {
                if (h.file() != null) {
                    hotspotByFile.put(normalizePath(h.file()), h);
                }
            }
        }

        Map<String, Integer> smellsByClass = new HashMap<>();
        if (details.codeSmells() != null) {
            for (CodeSmell smell : details.codeSmells()) {
                if (smell.className() != null) {
                    smellsByClass.merge(smell.className(), 1, Integer::sum);
                }
            }
        }

        for (CodeNode node : classNodes) {
            if (node.getKind() != NodeKind.CLASS) {
                continue;
            }
            HotspotAnalysis hotspot = findHotspot(node.getFilePath(), hotspotByFile);
            int smellCount = smellsByClass.getOrDefault(node.getSimpleName(),
                    smellsByClass.getOrDefault(node.getFqn(), 0));

            if (hotspot == null && smellCount == 0) {
                continue;
            }

            double score = computeClassRiskScore(hotspot, smellCount);
            node.setRiskScore(BigDecimal.valueOf(score).setScale(2, RoundingMode.HALF_UP));
            node.setRiskLevel(toRiskLevel(score));
        }
    }

    private HotspotAnalysis findHotspot(String filePath, Map<String, HotspotAnalysis> hotspotByFile) {
        if (filePath == null || hotspotByFile.isEmpty()) {
            return null;
        }
        String norm = normalizePath(filePath);
        HotspotAnalysis exact = hotspotByFile.get(norm);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, HotspotAnalysis> entry : hotspotByFile.entrySet()) {
            if (norm.endsWith(entry.getKey()) || entry.getKey().endsWith(norm)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private double computeClassRiskScore(HotspotAnalysis hotspot, int smellCount) {
        if (hotspot != null) {
            double raw = hotspot.complexity() * 2.5
                    + hotspot.codeSmellCount() * 12.0
                    + hotspot.dependencyCount() * 3.0
                    + hotspot.changeCount() * 2.0;
            return Math.min(100.0, Math.max(0.0, raw));
        }
        return Math.min(100.0, smellCount * 20.0);
    }

    private RiskLevel toRiskLevel(double score) {
        if (score >= 70.0) {
            return RiskLevel.HIGH;
        }
        if (score >= 40.0) {
            return RiskLevel.MEDIUM;
        }
        return RiskLevel.LOW;
    }

    private String normalizePath(String path) {
        String p = path.replace('\\', '/');
        while (p.startsWith("./")) {
            p = p.substring(2);
        }
        return p;
    }
}
