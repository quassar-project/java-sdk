package io.quassar.plugin;

import io.quassar.metamodel.Metamodels;
import io.quassar.javacode.MogramDecoratorGenerator;
import io.quassar.javacode.adapters.JavaCodeWriter;
import io.quassar.javacode.adapters.ResourceTemplates;
import io.quassar.javacode.adapters.TemplateFiles;
import io.quassar.javacode.domain.TemplateGenerator;
import io.quassar.javacode.model.JavaCode;
import io.quassar.javacode.model.TemplateDefinition;
import io.quassar.legio.PomLegio;
import io.quassar.templating.ports.TemplateReadException;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Mojo(name = "generate", defaultPhase = LifecyclePhase.GENERATE_SOURCES, threadSafe = true)
public final class TranslatorMojo extends AbstractMojo {
	@Parameter
	private final Output output = new Output();

	@Parameter
	private final Input input = new Input();

	@Parameter(alias = "input-model")
	private URL inputModel;

	@Parameter(alias = "input-templates")
	private String inputTemplates;

	@Parameter(alias = "output-package")
	private String outputPackage;

	@Parameter(alias = "output-directory")
	private File outputDirectory;

	@Parameter(required = true)
	private String mode;

	@Parameter(defaultValue = "${project}", readonly = true, required = true)
	private MavenProject project;

	@Override
	public void execute() throws MojoExecutionException {
		synchronizePomFiles();
		MavenDependencies dependencies = new MavenDependencies();
		if (!dependencies.isConfigured(project))
			throw new MojoExecutionException("Enable <extensions>true</extensions> on io.quassar:maven-plugin to add the required dependencies automatically");
		try {
			generate();
			dependencies.writePom(project);
		} catch (IOException | TemplateReadException exception) {
			throw new MojoExecutionException("Could not generate Quassar code: " + exception.getMessage(), exception);
		}
	}

	private void synchronizePomFiles() {
		try {
			var result = new PomLegio().synchronize(project.getBasedir().toPath());
			switch (result) {
				case XML_TO_LEGIO -> getLog().info("Synchronized pom.xml to pom.legio");
				case LEGIO_TO_XML -> getLog().info("Synchronized pom.legio to pom.xml");
				case UP_TO_DATE -> getLog().debug("pom.xml and pom.legio have the same modification time");
			}
		} catch (Exception exception) {
			getLog().warn("Could not synchronize pom.xml and pom.legio; continuing code generation: " + exception.getMessage());
		}
	}

	private void generate() throws IOException, TemplateReadException, MojoExecutionException {
		Mode generationMode = generationMode();
		if (generationMode == Mode.GENERATOR && !"maven-plugin".equals(project.getPackaging()))
			throw new MojoExecutionException("Set <packaging>maven-plugin</packaging> when using generator mode");
		URL metamodel = inputModel == null ? input.model : inputModel;
		String templateDirectory = inputTemplates == null ? input.templates : inputTemplates;
		var templatePath = project.getBasedir().toPath().resolve(templateDirectory == null ? "templates" : templateDirectory);
		var templateFiles = new TemplateFiles();
		List<TemplateDefinition> definitions = templateFiles.read(templatePath);

		String packageName = outputPackage == null ? output.packageName : outputPackage;
		if (packageName == null) packageName = project.getGroupId();
		File directory = outputDirectory == null ? output.directory : outputDirectory;
		var generatedSources = project.getBasedir().toPath()
			.resolve(directory == null ? "src/main/gen" : directory.getPath());

		var sourceDirectory = project.getBasedir().toPath().resolve(project.getBuild().getSourceDirectory());
		var starter = new ProjectStarter(sourceDirectory, packageName);
		boolean createStarter = !starter.hasJavaSources();
		List<JavaCode> code = new ArrayList<>();
		String modelClass = null;
		Optional<String> modelName = Optional.empty();
		if (metamodel != null) {
			String modelPackage = packageName.isEmpty() ? "model" : packageName + ".model";
			var schema = Metamodels.load(metamodel);
			modelName = schema.name();
			var generator = MogramDecoratorGenerator.from(schema).inPackage(modelPackage);
			code.addAll(generator.code());
			modelClass = modelPackage + "." + generator.modelClassName();
			if (createStarter && generationMode == Mode.INTERPRETER && definitions.isEmpty()) {
				starter.writeJsonTemplate(templatePath, schema);
				definitions = templateFiles.read(templatePath);
			}
		}
		List<JavaCode> templates = definitions.isEmpty() ? List.of()
			: new TemplateGenerator(new ResourceTemplates(TranslatorMojo.class, List.of("template-class")))
				.generate(packageName, definitions);
		code.addAll(templates);
		if (createStarter) {
			if (generationMode == Mode.GENERATOR) starter.writeMojo(modelName, modelClass, templates);
			else starter.writeInterpreter(modelClass, templates);
		}
		new JavaCodeWriter().write(code, generatedSources);
		project.addCompileSourceRoot(generatedSources.toAbsolutePath().toString());
		getLog().info("Generated " + code.size() + " Java classes in " + generatedSources);
	}

	private Mode generationMode() throws MojoExecutionException {
		if (mode == null || mode.isBlank())
			throw new MojoExecutionException("Configure <mode> as generator or interpreter.");
		return switch (mode) {
			case "interpreter" -> Mode.INTERPRETER;
			case "generator" -> Mode.GENERATOR;
			default -> throw new MojoExecutionException("Unknown mode '" + mode + "'. Use generator or interpreter.");
		};
	}

	public static final class Input {
		private URL model;
		private String templates;

		public void setModel(URL model) {
			this.model = model;
		}

		public void setTemplates(String templates) {
			this.templates = templates;
		}
	}

	public static final class Output {
		private String packageName;
		private File directory;

		public void setPackage(String packageName) {
			this.packageName = packageName;
		}

		public void setDirectory(File directory) {
			this.directory = directory;
		}
	}

	private enum Mode {
		GENERATOR, INTERPRETER
	}
}
