package cipm.consistency.vsum.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.apache.commons.io.FileUtils;

class PcmPoolUtility {
	/**
	 * A pooled PCM of a single commit.
	 */
	static final class PooledPcm {
		final int propagationNo;
		final String oldCommit;
		final String newCommit;

		private PooledPcm(int propagationNo, String oldCommit, String newCommit) {
			this.propagationNo = propagationNo;
			this.oldCommit = oldCommit;
			this.newCommit = newCommit;
		}
	}

	private Path pcmPoolPath;

	PcmPoolUtility(Path pcmPoolPath) {
		this.pcmPoolPath = pcmPoolPath;
	}

	/**
	 * Builds the file name under which the PCM repository model of a single propagation step is stored.
	 * 
	 * @param interval       the interval number.
	 * @param propagationNo  the propagation number.
	 * @param commitId       the commit identifier (either a single hash for the initial commit or a
	 *                       {@code old-new} hash pair).
	 * @return the file name.
	 */
	private String getPoolFileName(int interval, int propagationNo, String commitId) {
		return "pmca-I" + interval + "-" + propagationNo + "-" + commitId + ".repository";
	}

	/**
	 * Determines whether the propagation step with the given parameters was already processed. The
	 * existence of a repository model in the pool marks the step as done so that it does not have to be
	 * re-propagated.
	 * 
	 * @param interval      the interval number.
	 * @param propagationNo the propagation number.
	 * @param commitId      the commit identifier.
	 * @return true if the step was already propagated and stored.
	 */
	boolean isStepInPool(int interval, int propagationNo, String commitId) {
		return Files.exists(pcmPoolPath.resolve(getPoolFileName(interval, propagationNo, commitId)));
	}

	/**
	 * Copies the current PCM repository model in the VSUM into the pool for the given propagation step.
	 * 
	 * @param pcmFile       the path to the PCM repository model.
	 * @param interval      the interval number.
	 * @param propagationNo the propagation number.
	 * @param commitId      the commit identifier.
	 * @throws IOException if an IO operation fails.
	 */
	protected void copyPcmRepository(Path pcmFile, int interval, int propagationNo, String commitId) throws IOException {
		Path poolFile = pcmPoolPath.resolve(getPoolFileName(interval, propagationNo, commitId));
		Files.createDirectories(poolFile.getParent());
		FileUtils.copyFile(pcmFile.toFile(), poolFile.toFile());
	}
	
	/**
	 * Determines the stored single-commit step with the highest propagation number within the given
	 * interval. The initial step (propagation number {@code 0}) and the step covering the whole interval
	 * (propagation number {@code -1}) are ignored.
	 * 
	 * @param interval the interval number.
	 * @return the stored step with the highest propagation number, or null if no single-commit step was
	 *         stored yet.
	 * @throws IOException if the pool directory cannot be read.
	 */
	protected PooledPcm getLatestStepInPool(int interval) throws IOException {
		if (!Files.isDirectory(pcmPoolPath)) {
			return null;
		}

		var pcmFileNamePattern = Pattern.compile("^pmca-I" + interval + "-(\\d+)-(\\w+)-(\\w+)\\.repository$");
		PooledPcm latest = null;
		try (var stream = Files.list(pcmPoolPath)) {
			for (var iter = stream.iterator(); iter.hasNext();) {
				var file = iter.next();
				var matcher = pcmFileNamePattern.matcher(file.getFileName().toString());

				if (matcher.matches()) {
					int no = Integer.parseInt(matcher.group(1));
					if (no > 0 && (latest == null || no > latest.propagationNo)) {
						latest = new PooledPcm(no, matcher.group(2), matcher.group(3));
					}
				}
			}
		}

		return latest;
	}
}
