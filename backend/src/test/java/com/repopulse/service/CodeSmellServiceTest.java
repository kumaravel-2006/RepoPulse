package com.repopulse.service;

import com.repopulse.dto.CodeSmell;
import com.repopulse.dto.JavaClassAnalysis;
import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.JavaMethodAnalysis;
import com.repopulse.dto.SmellThresholds;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CodeSmellServiceTest {

    private final CodeSmellService service = new CodeSmellService();

    @Test
    void smallCleanRepoUsesFloorWithoutFalsePositives() {
        List<JavaMethodAnalysis> methods = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            methods.add(method("SmallService", "m" + i, 12 + (i % 8)));
        }
        List<JavaClassAnalysis> classes = List.of(
                clazz("C1", 60), clazz("C2", 70), clazz("C3", 80), clazz("C4", 90), clazz("C5", 100)
        );

        List<JavaFileAnalysis> files = List.of(file("Small.java", 400, methods, classes, List.of()));
        SmellThresholds thresholds = service.calculateAdaptiveThresholds(files);

        assertThat(thresholds.longMethodThreshold()).isEqualTo(30);
        assertThat(thresholds.largeClassThreshold()).isEqualTo(150);

        List<JavaFileAnalysis> updated = service.applyThresholds(files, thresholds);
        assertThat(updated.get(0).codeSmells()).isEmpty();
    }

    @Test
    void smallRepoCatchesOutlierBelowStaticThreshold() {
        List<JavaMethodAnalysis> methods = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            methods.add(method("OrderService", "step" + i, 10 + (i % 6)));
        }
        // 38 lines is below static 50, but clearly an outlier in a small repo (floor = 30)
        methods.add(method("OrderService", "giantHelper", 38));

        List<JavaClassAnalysis> classes = List.of(
                clazz("A", 40), clazz("B", 45), clazz("C", 50), clazz("D", 55),
                // 210 lines is below static 300, but clearly an outlier in a small repo
                clazz("GodSmall", 210)
        );

        List<JavaFileAnalysis> files = List.of(file("OrderService.java", 400, methods, classes, List.of()));
        SmellThresholds thresholds = service.calculateAdaptiveThresholds(files);

        assertThat(thresholds.longMethodThreshold()).isEqualTo(30);
        assertThat(thresholds.largeClassThreshold()).isEqualTo(150);

        List<CodeSmell> smells = service.applyThresholds(files, thresholds).get(0).codeSmells();
        assertThat(smells).anySatisfy(s -> {
            assertThat(s.smellType()).isEqualTo("LONG_METHOD");
            assertThat(s.methodName()).isEqualTo("giantHelper");
            assertThat(s.threshold()).isEqualTo(30);
        });
        assertThat(smells).anySatisfy(s -> {
            assertThat(s.smellType()).isEqualTo("LARGE_CLASS");
            assertThat(s.className()).isEqualTo("GodSmall");
            assertThat(s.threshold()).isEqualTo(150);
        });
    }

    @Test
    void largeRepoAdaptsUpwardWithoutFloodingNormalClasses() {
        List<JavaMethodAnalysis> methods = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            methods.add(method("EnterpriseService", "op" + i, 35 + i * 2));
        }
        List<JavaClassAnalysis> classes = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            classes.add(clazz("Service" + i, 180 + i * 20));
        }
        classes.add(clazz("MegaGodService", 750));

        List<JavaFileAnalysis> files = List.of(file("Enterprise.java", 20_000, methods, classes, List.of()));
        SmellThresholds thresholds = service.calculateAdaptiveThresholds(files);

        assertThat(thresholds.longMethodThreshold()).isGreaterThan(50).isLessThanOrEqualTo(100);
        assertThat(thresholds.largeClassThreshold()).isGreaterThan(300).isLessThanOrEqualTo(600);

        List<CodeSmell> smells = service.applyThresholds(files, thresholds).get(0).codeSmells();
        assertThat(smells).anySatisfy(s -> {
            assertThat(s.smellType()).isEqualTo("LARGE_CLASS");
            assertThat(s.className()).isEqualTo("MegaGodService");
        });
    }

    @Test
    void ceilingCapsThresholdsEvenIfEntireCodebaseIsBloated() {
        List<JavaMethodAnalysis> methods = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            methods.add(method("Legacy", "run" + i, 180 + i * 10));
        }
        List<JavaClassAnalysis> classes = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            classes.add(clazz("LegacyClass" + i, 800 + i * 50));
        }

        List<JavaFileAnalysis> files = List.of(file("Legacy.java", 10_000, methods, classes, List.of()));
        SmellThresholds thresholds = service.calculateAdaptiveThresholds(files);

        assertThat(thresholds.longMethodThreshold()).isEqualTo(100);
        assertThat(thresholds.largeClassThreshold()).isEqualTo(600);
    }

    @Test
    void applyThresholdsPreservesAstSmellsAndRecomputesSizeSmells() {
        CodeSmell staleLongMethod = new CodeSmell("LONG_METHOD", "Foo", "bar", 10, 42, 50, "stale");
        CodeSmell emptyCatch = new CodeSmell("EMPTY_CATCH", "Foo", "bar", 20, 0, 0, "Catch block is empty.");
        CodeSmell duplicate = new CodeSmell("DUPLICATE_CODE", "Foo", "bar", 10, 42, 42, "Duplicate");

        JavaFileAnalysis file = file(
                "Foo.java",
                200,
                List.of(method("Foo", "bar", 42)),
                List.of(clazz("Foo", 180)),
                List.of(staleLongMethod, emptyCatch, duplicate)
        );

        SmellThresholds smallThresholds = new SmellThresholds(30, 150, 4, 4);
        List<CodeSmell> updatedSmells = service.applyThresholds(List.of(file), smallThresholds).get(0).codeSmells();

        assertThat(updatedSmells).extracting(CodeSmell::smellType)
                .containsExactlyInAnyOrder("LONG_METHOD", "LARGE_CLASS", "EMPTY_CATCH", "DUPLICATE_CODE");
        assertThat(updatedSmells).filteredOn(s -> "LONG_METHOD".equals(s.smellType()))
                .singleElement()
                .satisfies(s -> assertThat(s.threshold()).isEqualTo(30));
    }

    private JavaMethodAnalysis method(String className, String name, int loc) {
        return new JavaMethodAnalysis(className, name, "void", List.of(), 0, loc, 1, 1, 1, "");
    }

    private JavaClassAnalysis clazz(String name, int loc) {
        return new JavaClassAnalysis(name, "com.example", loc, 1, 0, 0, List.of(), 0, 0, 1.0);
    }

    private JavaFileAnalysis file(
            String path,
            int loc,
            List<JavaMethodAnalysis> methods,
            List<JavaClassAnalysis> classes,
            List<CodeSmell> smells) {
        return new JavaFileAnalysis(
                path,
                loc,
                classes.stream().map(JavaClassAnalysis::name).toList(),
                methods,
                classes,
                smells,
                null
        );
    }
}
