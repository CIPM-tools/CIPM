package cipm.consistency.vsum.test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.io.FileUtils;
import org.apache.log4j.Logger;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import cipm.consistency.cpr.javapcm.CommitIntegrationJavaPCMChangePropagationSpecification;
import tools.vitruv.framework.propagation.ChangePropagationSpecification;

/**
 * A test class for the TeaStore.
 * 
 * @author Martin Armbruster
 */
public class TeaStoreCITest extends AbstractCITest {
	private static final Logger LOGGER = Logger.getLogger("cipm." + TeaStoreCITest.class.getSimpleName());
	private static final String COMMIT_TAG_1_0 = "b0d046e178dbaab7e045de57c01795ce5d1dac92";
	private static final String COMMIT_TAG_1_1 = "77733d9c6ab6680c6cc460c631cd408a588a595c";
	private static final String COMMIT_TAG_1_2 = "53c6efa1dca64a87e536d8c5a3dcc3c12ad933b5";
	private static final String COMMIT_TAG_1_2_1 = "f8f13f4390f80d3dc8adb0a6167938a688ddb45e";
	private static final String COMMIT_TAG_1_3 = "745469e55fad8a801a92b0be96dc009acbe7e3fb";
	private static final String COMMIT_TAG_1_3_1 = "de69e957597d20d4be17fc7db2a0aa2fb3a414f7";
	private static final List<String> INTERVAL_BORDERS = List.of(COMMIT_TAG_1_0, COMMIT_TAG_1_1, COMMIT_TAG_1_2,
			COMMIT_TAG_1_2_1, COMMIT_TAG_1_3, COMMIT_TAG_1_3_1);
	private int interval = 0;
	private PcmPoolUtility pcmPoolUtility;

	@Override
	protected String getTestPath() {
		return "target" + File.separator + "TeaStoreTest";
	}

	protected Path getModelDataPath() {
		return Paths.get(getTestPath(), "model-data");
	}

	/**
	 * Returns the directory in which the generated PCM repository models are stored.
	 * 
	 * @return the pool directory.
	 */
	protected Path getPcmPoolPath() {
		return Paths.get(getTestPath(), "pcm-pool");
	}

	@Override
	protected String getRepositoryPath() {
		return "https://github.com/DescartesResearch/TeaStore";
	}

	@Override
	protected String getSettingsPath() {
		return "teastore-exec-files" + File.separator + "settings.properties";
	}
	
	@Override
	protected String getReferenceRepositoryModelDirectoryName() {
		return "88c4015eef95daf39b60e7c8a8fed1ca4a4f8a57" + File.separator + "I" + interval;
	}
	
	@BeforeEach
	public void setUp() {
		// The super.setUp is directly called by the test methods for explicit control. Therefore, nothing should be done.
	}
	
	@AfterEach
	public void tearDown() {
		// The super.tearDown is directly called by the test methods for explicit control. Therefore, nothing should be done.
	}
	
	/**
	 * Propagates all single commits within the given interval borders. Already propagated steps are skipped
	 * so that an interrupted run can continue where it left off. If a step was already done, the
	 * committed model state of the highest step is restored from the backup repository and the
	 * remaining steps are propagated.
	 * 
	 * @param firstCommit the first commit (interval border).
	 * @param lastCommit  the last commit (interval border).
	 * @param start       the index of first commit from which the walk shall start.
	 * @return the list of successfully propagated commits.
	 */
	private List<String> propagateMultipleCommits(String firstCommit, String lastCommit, int start)
			throws Exception {
		super.setUp();
		List<String> successfulCommits = new ArrayList<>();
		var commits = convertToStringList(this.controller.getCommitChangePropagator().getWrapper()
				.getAllCommitsBetweenTwoCommits(firstCommit, lastCommit));
		commits.add(0, firstCommit);
		super.tearDown();

		int startIndex = start;
		
		// Resume from the highest already propagated step. The model data of this step is restored (after the
		// controller was shut down) so that the next propagation can continue. This is only done when the
		// commit is part of the current interval's commit range.
		var latest = pcmPoolUtility.getLatestStepInPool(this.interval);
		if (latest != null) {
			int resumeIndex = commits.indexOf(latest.newCommit);
			if (resumeIndex >= 0) {
				backupRepo.restoreModelData(latest, getModelDataPath());
				startIndex = resumeIndex;
			}
		}
		
		var oldCommit = commits.get(startIndex);
		successfulCommits.add(oldCommit);
		for (int idx = startIndex + 1; idx < commits.size(); idx++) {
			var newCommit = commits.get(idx);

			super.setUp();
			boolean result = executePropagationAndEvaluation(oldCommit, newCommit, idx);
			super.tearDown();

			if (result) {
				super.setUp();
				pcmPoolUtility.copyPcmRepository(
					this.controller.getVSUMFacade().getFileLayout().getPcmRepositoryPath(),
					this.interval,
					idx,
					oldCommit + "-" + newCommit
				);
				performIndependentEvaluation();
				super.tearDown();
				oldCommit = newCommit;
				successfulCommits.add(oldCommit);
			}
			Thread.sleep(5000);
		}
		return successfulCommits;
	}
	
	private List<String> convertToStringList(List<RevCommit> commits) {
		List<String> result = new ArrayList<>();
		for (RevCommit com : commits) {
			result.add(com.getId().getName());
		}
		return result;
	}

	@Test
	public void testTeaStore() throws Exception {
		Files.createDirectories(this.getPcmPoolPath());
		Path modelDir = this.getModelDataPath();
		Path tempModelDir = Paths.get(this.getTestPath(), "temp-models");
		List<List<String>> commitsInIntervals = new ArrayList<>();
		
		for (int intervalIdx = 0; intervalIdx < INTERVAL_BORDERS.size() - 1; intervalIdx++) {
			String intervalStart = INTERVAL_BORDERS.get(intervalIdx);
			String intervalEnd = INTERVAL_BORDERS.get(intervalIdx + 1);
			this.interval = intervalIdx;
			
			Path intervalDoneMarker = getIntervalDoneMarker();
			if (Files.exists(intervalDoneMarker)) {
				LOGGER.info("Interval " + this.interval + " was already completed. Skipping it.");
				continue;
			}
			
			// Clean up leftovers from an interrupted previous run.
			FileUtils.deleteDirectory(tempModelDir.toFile());
			if (pcmPoolUtility.isStepInPool(this.interval, 0, intervalStart)) {
				// The initial commit was already propagated. Restore its propagated state so that
				// the remaining steps start from it regardless of the state an interrupted run left behind.
				backupRepo.restoreModelData(null, modelDir);
			} else {
				// The initial commit was not propagated yet. Remove stale model data (e.g. from the
				// previous interval or an interrupted run) so that the propagation can start anew.
				FileUtils.deleteDirectory(modelDir.toFile());
				
				// Propagate and evaluate initial commit.
				super.setUp();
				executePropagationAndEvaluation(null, intervalStart, 0);
				pcmPoolUtility.copyPcmRepository(this.controller.getVSUMFacade().getFileLayout().getPcmRepositoryPath(),
						this.interval, 0, intervalStart);
				super.tearDown();
				super.setUp();
				performIndependentEvaluation();
				super.tearDown();
			}
			FileUtils.copyDirectory(modelDir.toFile(), tempModelDir.toFile());
			
			// Propagate and evaluate all changes between interval borders (skipped if already done).
			if (!pcmPoolUtility.isStepInPool(this.interval, -1, intervalStart + "-" + intervalEnd)) {
				super.setUp();
				executePropagationAndEvaluation(intervalStart, intervalEnd, 1);
				pcmPoolUtility.copyPcmRepository(this.controller.getVSUMFacade().getFileLayout().getPcmRepositoryPath(),
						this.interval, -1, intervalStart + "-" + intervalEnd);
				super.tearDown();
				super.setUp();
				performIndependentEvaluation();
				super.tearDown();
			}
			FileUtils.deleteDirectory(modelDir.toFile());
			FileUtils.copyDirectory(tempModelDir.toFile(), modelDir.toFile());
			FileUtils.deleteDirectory(tempModelDir.toFile());
			
			// Propagate all single commits within the interval borders. If a previous run was interrupted,
			// it is resumed from the highest propagated step. Already propagated steps are skipped.
			var successfulCommits = propagateMultipleCommits(intervalStart, intervalEnd, 0);
			commitsInIntervals.add(successfulCommits);
			Files.createFile(intervalDoneMarker);
			FileUtils.deleteDirectory(modelDir.toFile());
		}
	}
	
	/**
	 * Returns the marker file whose existence indicates that the current interval was completely processed.
	 * 
	 * @return the marker file.
	 */
	private Path getIntervalDoneMarker() {
		return getPcmPoolPath().resolve(this.interval + ".done");
	}
	
	@Override
	protected ChangePropagationSpecification getJavaPCMSpecification() {
		return new CommitIntegrationJavaPCMChangePropagationSpecification();
	}
}
