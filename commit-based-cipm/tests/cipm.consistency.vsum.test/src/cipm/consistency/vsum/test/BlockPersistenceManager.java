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

import org.apache.log4j.Logger;
import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.InternalEObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.resource.impl.ResourceSetImpl;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;

import cipm.consistency.measurements.Measurements;
import cipm.consistency.measurements.MeasurementsBlock;
import cipm.consistency.measurements.MeasurementsFactory;
import cipm.consistency.measurements.MeasurementsRepository;
import tools.cipm.views.measurements.MeasurementsView;

/**
 * Shared utility methods for persisting measurement blocks, managing EMF proxy
 * references, and exporting measurements models.
 *
 * @author Manar Mazkatli
 */
public final class BlockPersistenceManager {

    private static final Logger LOGGER = Logger.getLogger(BlockPersistenceManager.class);

    private BlockPersistenceManager() { }

    public static void persistBlockFromView(int blockIndex, MeasurementsView view,
            Path blocksOutputPath) throws IOException {
        Measurements viewCopy = null;
        for (var root : view.getRootObjects()) {
            if (root instanceof Measurements) {
                viewCopy = (Measurements) root;
                break;
            }
        }

        if (viewCopy == null || viewCopy.getRepositories().isEmpty()) {
            LOGGER.warn("No measurements in view for block " + blockIndex);
            return;
        }

        String fileName = String.format("block_%04d.measurements", blockIndex);
        Path filePath = blocksOutputPath.resolve(fileName);

        ResourceSet resourceSet = new ResourceSetImpl();
        resourceSet.getResourceFactoryRegistry().getExtensionToFactoryMap()
            .put("measurements", new XMIResourceFactoryImpl());

        Resource resource = resourceSet.createResource(
            URI.createFileURI(filePath.toAbsolutePath().toString()));
        resource.getContents().add(viewCopy);
        resource.save(null);

        resource.unload();
        resourceSet.getResources().clear();
    }

    public static void replaceVsumBlocksWithProxies(int totalBlocks,
            Measurements vsumMeas, Path blocksOutputPath) {
        if (vsumMeas == null || vsumMeas.getRepositories().isEmpty()) {
            LOGGER.warn("No Measurements model in VSUM for proxy replacement");
            return;
        }

        MeasurementsRepository repo = vsumMeas.getRepositories().get(0);
        repo.getBlocks().clear();

        int proxyCount = 0;
        for (int i = 0; i < totalBlocks; i++) {
            String blockFileName = String.format("block_%04d.measurements", i);
            Path blockFilePath = blocksOutputPath.resolve(blockFileName);

            if (Files.exists(blockFilePath)) {
                MeasurementsBlock proxyBlock = MeasurementsFactory.eINSTANCE.createMeasurementsBlock();
                URI blockURI = URI.createFileURI(blockFilePath.toAbsolutePath().toString());
                URI fragmentURI = blockURI.appendFragment("//@repositories.0/@blocks.0");
                ((InternalEObject) proxyBlock).eSetProxyURI(fragmentURI);
                repo.getBlocks().add(proxyBlock);
                proxyCount++;
            }
        }

        System.out.println();
        System.out.println("--- VSUM Proxy Replacement ---");
        System.out.println("  Replaced " + proxyCount + " empty blocks with proxy references");
    }

    public static void exportVsumMeasurementsToResults(Measurements vsumMeas, Path resultsPath) {
        if (vsumMeas == null) {
            LOGGER.warn("No Measurements model in VSUM to export");
            return;
        }

        try {
            Path measOutputPath = resultsPath.resolve("measurements")
                .resolve("measurements_vsum.measurements");

            ResourceSet rs = new ResourceSetImpl();
            rs.getResourceFactoryRegistry().getExtensionToFactoryMap()
                .put("measurements", new XMIResourceFactoryImpl());

            Resource resource = rs.createResource(
                URI.createFileURI(measOutputPath.toAbsolutePath().toString()));
            resource.getContents().add(vsumMeas);
            resource.save(null);

            int blockCount = 0;
            if (!vsumMeas.getRepositories().isEmpty()) {
                blockCount = vsumMeas.getRepositories().get(0).getBlocks().size();
            }

            System.out.println();
            System.out.println("--- VSUM Measurements Export ---");
            System.out.println("  File: " + measOutputPath.toAbsolutePath());
            System.out.println("  Blocks: " + blockCount + " (with proxy hrefs to block files)");
        } catch (IOException e) {
            LOGGER.warn("Failed to export VSUM measurements: " + e.getMessage());
        }
    }
}
