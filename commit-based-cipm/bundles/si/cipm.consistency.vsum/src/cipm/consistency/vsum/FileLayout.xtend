package cipm.consistency.vsum

import org.eclipse.emf.common.util.URI
import java.nio.file.Path
import org.eclipse.xtend.lib.annotations.Accessors

/**
 * Internal layout for the file and directory structure.
 * 
 * @author Martin Armbruster
 */
@Accessors
class FileLayout {
	static final String modelDirName = "model-data";
	static final String vsumDirName = "vsum";
	static final String pcmDirName = "pcm";
	static final String pcmRepositoryFileName = "Repository.repository";
	static final String pcmSystemFileName = "System.system";
	static final String pcmAllocationFileName = "Allocation.allocation";
	static final String pcmUsageModelFileName = "Usage.usagemodel";
	static final String pcmResourceEnvironmentFileName = "ResourceEnvironment.resourceenvironment";
	static final String imDirName = "im";
	static final String imFileName = "InstrumentationModel.imm";
	static final String javaDirName = "java";
	static final String commitsFileName = ".commits";
	static final String runningFileName = ".running";
	Path rootPath;
	Path modelDirPath;
	Path vsumPath;
	Path pcmRepositoryPath;
	URI pcmRepositoryURI;
	Path pcmSystemPath;
	URI pcmSystemURI;
	Path pcmAllocationPath;
	URI pcmAllocationURI;
	Path pcmUsageModelPath;
	URI pcmUsageModelURI;
	Path pcmResourceEnvironmentPath;
	URI pcmResourceEnvironmentURI;
	Path imPath;
	URI imURI;
	Path javaPath;
	Path commitsPath;
	Path runningPath;
	
	new(Path rootDir) {
		rootPath = rootDir;
		modelDirPath = rootDir.resolve(modelDirName);
		vsumPath = modelDirPath.resolve(vsumDirName);
		var pcm = modelDirPath.resolve(pcmDirName);
		pcmRepositoryPath = pcm.resolve(pcmRepositoryFileName).toAbsolutePath();
		pcmRepositoryURI = URI.createFileURI(pcmRepositoryPath.toString());
		pcmSystemPath = pcm.resolve(pcmSystemFileName).toAbsolutePath();
		pcmSystemURI = URI.createFileURI(pcmSystemPath.toString());
		pcmAllocationPath = pcm.resolve(pcmAllocationFileName).toAbsolutePath();
		pcmAllocationURI = URI.createFileURI(pcmAllocationPath.toString());
		pcmUsageModelPath = pcm.resolve(pcmUsageModelFileName).toAbsolutePath();
		pcmUsageModelURI = URI.createFileURI(pcmUsageModelPath.toString());
		pcmResourceEnvironmentPath = pcm.resolve(pcmResourceEnvironmentFileName).toAbsolutePath();
		pcmResourceEnvironmentURI = URI.createFileURI(pcmResourceEnvironmentPath.toString());
		var imDir = modelDirPath.resolve(imDirName);
		imPath = imDir.resolve(imFileName).toAbsolutePath();
		imURI = URI.createFileURI(imPath.toString());
		javaPath = modelDirPath.resolve(javaDirName);
		commitsPath = modelDirPath.resolve(commitsFileName);
		runningPath = modelDirPath.resolve(runningFileName);
	}
}
