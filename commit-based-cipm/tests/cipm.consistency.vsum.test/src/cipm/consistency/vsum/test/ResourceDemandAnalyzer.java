/*******************************************************************************
 * Copyright (c) 2025
 * Karlsruhe Institute of Technology (KIT)
 *
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v2.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 *
 * Contributors:
 *     Manar Mazkatli - initial API and implementation
 ******************************************************************************/
package cipm.consistency.vsum.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.log4j.Logger;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import org.palladiosimulator.pcm.repository.Repository;
import org.palladiosimulator.pcm.seff.InternalAction;

/**
 * Shared utility methods for capturing, comparing, and exporting PCM resource demands.
 *
 * @author Manar Mazkatli
 */
public final class ResourceDemandAnalyzer {

    private static final Logger LOGGER = Logger.getLogger(ResourceDemandAnalyzer.class);

    private ResourceDemandAnalyzer() { }

    public static Map<String, String> captureResourceDemands(Repository repo) {
        Map<String, String> demands = new HashMap<>();
        if (repo == null) return demands;

        repo.getComponents__Repository().forEach(component -> {
            component.eAllContents().forEachRemaining(obj -> {
                if (obj instanceof InternalAction) {
                    InternalAction action = (InternalAction) obj;
                    demands.put(action.getId(), getResourceDemandSpec(action));
                }
            });
        });
        LOGGER.info("Captured " + demands.size() + " initial resource demands");
        return demands;
    }

    public static int checkAndPrintChanges(Repository vsumRepo, Map<String, String> initialDemands) {
        if (vsumRepo == null) {
            System.out.println("  No PCM Repository in VSUM");
            return 0;
        }

        int updatedCount = 0;
        int totalActions = 0;

        for (var component : vsumRepo.getComponents__Repository()) {
            var iter = component.eAllContents();
            while (iter.hasNext()) {
                EObject obj = iter.next();
                if (obj instanceof InternalAction) {
                    InternalAction action = (InternalAction) obj;
                    totalActions++;

                    String currentSpec = getResourceDemandSpec(action);
                    String initialSpec = initialDemands.get(action.getId());

                    if (initialSpec != null && !initialSpec.equals(currentSpec)) {
                        updatedCount++;
                        System.out.println("  CHANGED: " + action.getEntityName()
                            + " (ID: " + action.getId() + ")");
                        System.out.println("    Before: " + initialSpec);
                        System.out.println("    After:  " + currentSpec);
                    }
                }
            }
        }

        System.out.println("  Total InternalActions in VSUM PCM: " + totalActions);
        return updatedCount;
    }

    public static String getResourceDemandSpec(InternalAction action) {
        if (action.getResourceDemand_Action().isEmpty()) {
            return "EMPTY";
        }
        return action.getResourceDemand_Action().stream()
            .map(rd -> rd.getSpecification_ParametericResourceDemand() != null
                ? rd.getSpecification_ParametericResourceDemand().getSpecification()
                : "null")
            .collect(Collectors.joining(","));
    }

    public static void exportPcmToResults(Repository vsumRepo, Path resultsPath) {
        try {
            Path pcmOutputDir = resultsPath.resolve("pcm");
            Files.createDirectories(pcmOutputDir);

            Repository copy = (Repository) org.eclipse.emf.ecore.util.EcoreUtil.copy(vsumRepo);

            Path filePath = pcmOutputDir.resolve("Repository.repository");
            ResourceSet resourceSet = new ResourceSetImpl();
            resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap()
                .put("repository", new XMIResourceFactoryImpl());

            Resource resource = resourceSet.createResource(
                URI.createFileURI(filePath.toAbsolutePath().toString()));
            resource.getContents().add(copy);
            resource.save(null);

            resource.unload();
            resourceSet.getResources().clear();
        } catch (IOException e) {
            LOGGER.warn("Failed to export VSUM PCM: " + e.getMessage());
        }
    }
}
