package cipm.consistency.vsum.test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ResetCommand.ResetType;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevCommit;

import cipm.consistency.vsum.test.PcmPoolUtility.PooledPcm;

class BackupRepository {
    private Path repoPath;

    BackupRepository(Path repoPath) {
        this.repoPath = repoPath;
    }

    /**
	 * Builds the message of the backup repository commit that stores the propagated state.
	 * 
	 * @param oldCommit the old commit. Can be null.
	 * @param newCommit the new commit.
	 * @param num       the number of the propagation.
	 * @return the commit message.
	 */
	String getPropagationCommitMessage(String oldCommit, String newCommit, int num) {
		return "Changes: " + oldCommit + " to " + newCommit + " (" + num + ")";
	}

    void updateBackupRepository(String commitMessage, Consumer<Path> repositoryUpdater) throws Exception {
		Path gitDir = repoPath.resolve(".git");
		Git copy;
		if (Files.notExists(gitDir)) {
			copy = Git.init().setDirectory(repoPath.toFile()).call();
		} else {
			copy = Git.open(gitDir.toFile());
		}
		repositoryUpdater.accept(repoPath);
		copy.add().addFilepattern(".").call();
		copy.commit().setAuthor("CIPM", "").setMessage(commitMessage).call();
		copy.getRepository().close();
		copy.close();
	}

	/**
	 * Restores the latest model data directory.
	 * 
	 * @param pooledPcm the state of the commit to restore.
	 * @throws IllegalStateException if the backup repository or the commit does not exist.
	 * @throws Exception if an IO or Git operation fails.
	 */
	void restoreModelData(PooledPcm pooledPcm, Path modelDir) throws Exception {
		if (Files.notExists(repoPath.resolve(".git"))) {
			throw new IllegalStateException("No backup repository available for restoring the model data.");
		}

		Git backupGit = Git.open(repoPath.toFile());
		try {
			RevCommit chosen = findLastCommitWithMessage(backupGit, getPropagationCommitMessage(pooledPcm.oldCommit, pooledPcm.newCommit, pooledPcm.propagationNo));
			if (chosen == null) {
				throw new IllegalStateException("No commit found in the backup repository for '"
					+ pooledPcm.propagationNo + " (" + pooledPcm.oldCommit + "-" + pooledPcm.newCommit + ")'.");
			}

			ObjectId originalHead = backupGit.getRepository().resolve("HEAD");
			FileUtils.deleteDirectory(modelDir.toFile());
			Files.createDirectories(modelDir);
			backupGit.reset().setRef(chosen.getName()).setMode(ResetType.HARD).call();
			try {
				copyNonGitContents(repoPath, modelDir);
			} finally {
				backupGit.reset().setRef(originalHead.getName()).setMode(ResetType.HARD).call();
			}
		} finally {
			backupGit.getRepository().close();
			backupGit.close();
		}
	}

	/**
	 * Finds the most recent commit whose message contains the given message.
	 * 
	 * @param git           the backup repository.
	 * @param commitMessage the message.
	 * @return the matching commit, or null if no commit matches.
	 * @throws Exception if a Git operation fails.
	 */
	private RevCommit findLastCommitWithMessage(Git git, String commitMessage) throws Exception {
		for (RevCommit commit : git.log().all().call()) {
			String msg = commit.getFullMessage();
			if (msg != null && msg.contains(commitMessage)) {
				return commit;
			}
		}
		return null;
	}

	/**
	 * Copies all files and directories of the source directory except the Git directory into the target
	 * directory.
	 * 
	 * @param source the source directory.
	 * @param target the target directory.
	 * @throws IOException if an IO operation fails.
	 */
	private void copyNonGitContents(Path source, Path target) throws IOException {
		try (var contents = Files.list(source)) {
			for (var entry : (Iterable<Path>) contents::iterator) {
				if (".git".equals(entry.getFileName().toString())) {
					continue;
				}
				Path destination = target.resolve(entry.getFileName());
				if (Files.isDirectory(entry)) {
					FileUtils.copyDirectory(entry.toFile(), destination.toFile());
				} else {
					FileUtils.copyFile(entry.toFile(), destination.toFile());
				}
			}
		}
	}
}
