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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.apache.log4j.BasicConfigurator;
import org.apache.log4j.Level;
import org.apache.log4j.Logger;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.palladiosimulator.pcm.repository.Repository;
import org.palladiosimulator.pcm.repository.RepositoryPackage;

import cipm.consistency.base.shared.pcm.util.PCMUtils;
import cipm.consistency.cpr.measurementshelper.MeasurementsHelper;
import cipm.consistency.measurements.Measurements;
import cipm.consistency.measurements.MeasurementsPackage;
import cipm.consistency.models.im.ImFacade;
import cipm.consistency.models.measurements.MeasurementsFacade;
import cipm.consistency.models.pcm.PcmFacade;
import cipm.consistency.vsum.VsumFacadeImpl;
import mir.reactions.measurementsInit.MeasurementsInitChangePropagationSpecification;
import mir.reactions.measurementsPcmUpdate.MeasurementsPcmUpdateChangePropagationSpecification;
import mir.reactions.pcmInit.PcmInitChangePropagationSpecification;
import tools.vitruv.change.correspondence.Correspondence;
import tools.vitruv.change.correspondence.view.EditableCorrespondenceModelView;
import tools.vitruv.change.propagation.ChangePropagationSpecification;
import tools.vitruv.framework.views.changederivation.DefaultStateBasedChangeResolutionStrategy;

/**
 * Common base class for all VSUM integration tests.
 *
 * <p>Provides shared logging setup, facade initialization, VSUM creation,
 * correspondence verification, and common finder methods.</p>
 *
 * @author Manar Mazkatli
 */
public abstract class AbstractVsumIntegrationTest {

    private static final Logger LOGGER = Logger.getLogger(AbstractVsumIntegrationTest.class);

    protected static final Path TEST_INPUT_PATH = Path.of("testData", "shortMeasurementsTest");

    protected VsumFacadeImpl vsumFacade;
    protected PcmFacade pcmFacade;
    protected ImFacade imFacade;
    protected MeasurementsFacade measurementsFacade;

    /** Initial resource demands captured before VSUM processing. */
    protected Map<String, String> initialResourceDemands;

    // --- Abstract methods that subclasses must provide ---

    protected abstract Path getTestResultsPath();

    protected abstract String getMonitoringPath();

    // --- Overridable hooks ---

    /** Called before facade initialization to configure calibration strategy. */
    protected void configureMeasurementsHelper() { }

    /** Whether this test uses a blocks output directory. */
    protected boolean hasBlocksOutput() { return false; }

    /** Path where block files are persisted. Override if different from default. */
    protected Path getBlocksOutputPath() {
        return getTestResultsPath().resolve("blocks");
    }

    /** Whether to capture initial PCM resource demands during setUp. */
    protected boolean shouldCaptureInitialResourceDemands() { return false; }

    /** Additional setup after VSUM initialization. Subclasses can override. */
    protected void afterVsumInitialized() { }

    @BeforeAll
    public static void setupLogging() {
        BasicConfigurator.configure();
        Logger.getRootLogger().setLevel(Level.INFO);
        Logger.getLogger("tools.vitruv").setLevel(Level.WARN);
        Logger.getLogger("mir.reactions").setLevel(Level.DEBUG);
        Logger.getLogger("cipm.consistency.cpr").setLevel(Level.DEBUG);

        PCMUtils.loadPCMModels();
        PCMUtils.initVitruvius();
    }

    @BeforeEach
    public void setUp() throws IOException {
        Path resultsPath = getTestResultsPath();
        System.out.println("Working directory: " + Path.of(".").toAbsolutePath());
        System.out.println("Results path: " + resultsPath.toAbsolutePath());

        cleanupResultsDirectory();

        Files.createDirectories(resultsPath.resolve("im"));
        Files.createDirectories(resultsPath.resolve("measurements"));
        Files.createDirectories(resultsPath.resolve("vsum"));
        if (hasBlocksOutput()) {
            Files.createDirectories(getBlocksOutputPath());
        }

        configureMeasurementsHelper();

        pcmFacade = new PcmFacade();
        imFacade = new ImFacade();
        measurementsFacade = new MeasurementsFacade();
        vsumFacade = new VsumFacadeImpl();
        vsumFacade.setHeadlessMode(true);

        pcmFacade.initialize(TEST_INPUT_PATH.resolve("pcm"));
        imFacade.initialize(resultsPath.resolve("im"));
        measurementsFacade.initialize(resultsPath.resolve("measurements"));

        if (shouldCaptureInitialResourceDemands()) {
            initialResourceDemands = ResourceDemandAnalyzer.captureResourceDemands(
                pcmFacade.getInMemoryPCM().getRepository());
        }

        List<ChangePropagationSpecification> changeSpecs = new ArrayList<>();
        changeSpecs.add(new PcmInitChangePropagationSpecification());
        changeSpecs.add(new MeasurementsInitChangePropagationSpecification());
        changeSpecs.add(new MeasurementsPcmUpdateChangePropagationSpecification());

        vsumFacade.initialize(
            resultsPath.resolve("vsum"),
            List.of(pcmFacade, imFacade, measurementsFacade),
            changeSpecs,
            new DefaultStateBasedChangeResolutionStrategy()
        );

        LOGGER.info("VSUM initialized. Results: " + resultsPath.toAbsolutePath());
        verifyCorrespondences();
        afterVsumInitialized();
    }

    @AfterEach
    public void tearDown() {
        MeasurementsHelper.resetToDefault();
        if (vsumFacade != null && vsumFacade.getVsum() != null) {
            vsumFacade.getVsum().dispose();
        }
    }

    // --- Shared utility methods ---

    protected void cleanupResultsDirectory() throws IOException {
        Path resultsPath = getTestResultsPath();
        if (Files.exists(resultsPath)) {
            Files.walk(resultsPath)
                .sorted(Comparator.reverseOrder())
                .forEach(path -> {
                    try { Files.delete(path); } catch (IOException e) { }
                });
        }
    }

    protected void verifyCorrespondences() {
        EditableCorrespondenceModelView<Correspondence> corrView = vsumFacade.getCorrespondenceView();
        if (corrView == null) {
            LOGGER.error("Cannot access correspondence model view");
            return;
        }

        boolean repoOk = false, measOk = false, linkOk = false;
        try {
            repoOk = corrView.getCorrespondingEObjects(RepositoryPackage.Literals.REPOSITORY, null)
                .stream().anyMatch(e -> e instanceof Repository);
        } catch (Exception e) { /* ignore */ }

        try {
            measOk = corrView.getCorrespondingEObjects(MeasurementsPackage.Literals.MEASUREMENTS, null)
                .stream().anyMatch(e -> e instanceof Measurements);
        } catch (Exception e) { /* ignore */ }

        Measurements vsumMeas = findMeasurementsInVsum();
        if (vsumMeas != null) {
            try {
                linkOk = corrView.getCorrespondingEObjects(vsumMeas, null)
                    .stream().anyMatch(e -> e instanceof Repository);
            } catch (Exception e) { /* ignore */ }
        }

        LOGGER.info("Correspondences: Repo=" + (repoOk ? "OK" : "MISSING")
            + ", Meas=" + (measOk ? "OK" : "MISSING")
            + ", Link=" + (linkOk ? "OK" : "MISSING"));
    }

    protected Measurements findMeasurementsInVsum() {
        for (var model : vsumFacade.getVsum().getViewSourceModels()) {
            for (var content : model.getContents()) {
                if (content instanceof Measurements) {
                    return (Measurements) content;
                }
            }
        }
        return null;
    }

    protected Repository findRepositoryInVsum() {
        for (var model : vsumFacade.getVsum().getViewSourceModels()) {
            for (var content : model.getContents()) {
                if (content instanceof Repository) {
                    return (Repository) content;
                }
            }
        }
        return null;
    }

    protected Path findMonitoringDirectory() {
        return KiekerRecordHelper.findMonitoringDirectory(getMonitoringPath());
    }
}
