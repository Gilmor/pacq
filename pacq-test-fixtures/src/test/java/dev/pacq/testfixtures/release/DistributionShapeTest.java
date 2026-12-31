/*
 * Copyright 2026 the pacq authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.pacq.testfixtures.release;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Guards the distribution shape: no SPI auto-discovery and no fat JAR in any reactor module. */
class DistributionShapeTest {

    private static final int MIN_MODULES = 6;

    @Test
    void test_reactorModules_haveNoMetaInfServicesDirectory() {
        Path root = RepoFiles.repoRoot();
        List<String> modules = RepoFiles.moduleNames(root);

        List<String> offenders = new ArrayList<>();
        for (String module : modules) {
            if (Files.exists(root.resolve(module).resolve("src/main/resources/META-INF/services"))) {
                offenders.add(module + ": META-INF/services");
            }
            Path moduleInfo = root.resolve(module).resolve("src/main/java/module-info.java");
            if (Files.exists(moduleInfo) && RepoFiles.readString(moduleInfo).contains("provides ")) {
                offenders.add(module + ": module-info provides");
            }
        }

        assertThat(modules).as("reactor modules inspected").hasSizeGreaterThanOrEqualTo(MIN_MODULES);
        assertThat(offenders).as("modules declaring SPI (META-INF/services or JPMS provides)").isEmpty();
    }

    @Test
    void test_reactorPoms_declareNeitherShadeNorAssemblyPlugin() {
        Path root = RepoFiles.repoRoot();
        List<String> modules = RepoFiles.moduleNames(root);

        List<String> offenders = new ArrayList<>();
        int inspected = 0;
        List<Path> poms = new ArrayList<>();
        poms.add(root.resolve("pom.xml"));
        for (String module : modules) {
            poms.add(root.resolve(module).resolve("pom.xml"));
        }
        for (Path pom : poms) {
            String content = RepoFiles.readString(pom);
            inspected++;
            if (content.contains("maven-shade-plugin") || content.contains("maven-assembly-plugin")) {
                offenders.add(RepoFiles.relative(root, pom));
            }
        }

        assertThat(modules).as("reactor modules inspected").hasSizeGreaterThanOrEqualTo(MIN_MODULES);
        assertThat(inspected).as("reactor POMs inspected (modules + root)").isEqualTo(modules.size() + 1);
        assertThat(offenders).as("POMs declaring maven-shade-plugin or maven-assembly-plugin").isEmpty();
    }
}
