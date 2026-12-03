package io.quassar.legio.adapters.maven;

import io.quassar.legio.model.LegioDocument;
import io.quassar.legio.ports.LegioSyntaxParser;
import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.model.Repository;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class LegioDocumentToMavenModelTranslator {
    private static final String PLUGIN_GROUP = "org.apache.maven.plugins";
    private static final String MANIFEST_TRANSFORMER =
        "org.apache.maven.plugins.shade.resource.ManifestResourceTransformer";

    private final LegioSyntaxParser parser;

    LegioDocumentToMavenModelTranslator(LegioSyntaxParser parser) {
        this.parser = parser;
    }

    Model translate(String source, Model existingPom) {
        Model model = existingPom == null ? new Model() : existingPom;
        if (model.getModelVersion() == null) model.setModelVersion("4.0.0");

        TranslationState state = new TranslationState();
        for (LegioDocument.Statement statement : parser.parse(source).statements())
            translateSection(model, statement, state);

        state.clearMissingSections(model);
        validateProject(model);
        return model;
    }

    private void translateSection(Model model, LegioDocument.Statement statement, TranslationState state) {
        String[] header = statement.text().split("\\s+", 2);
        switch (header[0]) {
            case "project" -> translateProject(model, statement, header, state);
            case "properties" -> translateProperties(model, statement, state);
            case "dependencies" -> translateDependencies(model, statement, state);
            case "repositories" -> translateRepositories(model, statement, state);
            case "build" -> translateBuild(model, statement, header, state);
            default -> throw syntax("Unsupported section '" + header[0] + "'", statement);
        }
    }

    private void translateProject(Model model, LegioDocument.Statement statement, String[] header, TranslationState state) {
        String[] coordinates = header.length == 2 ? header[1].split(":", 3) : new String[0];
        if (coordinates.length != 3) throw syntax("Project must use groupId:artifactId:version", statement);
        state.project = true;

        model.setGroupId(coordinates[0]);
        model.setArtifactId(coordinates[1]);
        model.setVersion(coordinates[2]);
        model.setName(null);
        model.setDescription(null);
        model.setUrl(null);

        for (LegioDocument.Statement child : statement.children()) {
            Assignment assignment = assignment(child);
            setProjectValue(model, assignment.name(), toMavenValue(unliteral(assignment.value())), child);
        }
    }

    private void translateProperties(Model model, LegioDocument.Statement statement, TranslationState state) {
        state.properties = true;
        model.getProperties().clear();
        for (LegioDocument.Statement child : statement.children()) {
            Assignment property = assignment(child);
            model.getProperties().setProperty(property.name(), toMavenValue(unliteral(property.value())));
        }
    }

    private void translateDependencies(Model model, LegioDocument.Statement statement, TranslationState state) {
        state.dependencies = true;
        List<Dependency> previous = new ArrayList<>(model.getDependencies());
        List<Dependency> declared = new ArrayList<>();
        for (LegioDocument.Statement child : statement.children()) {
            Dependency parsed = dependency(child);
            Dependency existing = previous.stream().filter(item -> sameCoordinates(item, parsed)).findFirst().orElse(null);
            declared.add(existing == null ? parsed : mergeDependency(existing, parsed));
        }
        model.getDependencies().clear();
        model.getDependencies().addAll(declared);
    }

    private Dependency mergeDependency(Dependency existing, Dependency declared) {
        Dependency merged = existing.clone();
        merged.setVersion(declared.getVersion());
        if (declared.getScope() != null) merged.setScope(declared.getScope());
        if (declared.getType() != null) merged.setType(declared.getType());
        if (Boolean.TRUE.equals(declared.isOptional())) merged.setOptional(true);
        return merged;
    }

    private boolean sameCoordinates(Dependency left, Dependency right) {
        return Objects.equals(left.getGroupId(), right.getGroupId())
            && Objects.equals(left.getArtifactId(), right.getArtifactId())
            && Objects.equals(left.getVersion(), right.getVersion());
    }

    private void translateRepositories(Model model, LegioDocument.Statement statement, TranslationState state) {
        state.repositories = true;
        List<Repository> oldRepositories = new ArrayList<>(model.getRepositories());
        List<Repository> oldPluginRepositories = new ArrayList<>(model.getPluginRepositories());
        List<Repository> declaredRepositories = new ArrayList<>();
        List<Repository> declaredPluginRepositories = new ArrayList<>();

        for (LegioDocument.Statement child : statement.children()) {
            Repository parsed = repository(child);
            boolean plugin = parsed.getId().startsWith("legio-plugin-repository-");
            List<Repository> candidates = plugin ? oldPluginRepositories : oldRepositories;
            Repository existing = candidates.stream().filter(item -> Objects.equals(item.getUrl(), parsed.getUrl()))
                .findFirst().orElse(null);
            Repository merged = mergeRepository(existing, parsed);
            (plugin ? declaredPluginRepositories : declaredRepositories).add(merged);
        }

        model.getRepositories().clear();
        model.getRepositories().addAll(declaredRepositories);
        model.getPluginRepositories().clear();
        model.getPluginRepositories().addAll(declaredPluginRepositories);
    }

    private Repository mergeRepository(Repository existing, Repository declared) {
        if (existing == null) return declared;
        Repository merged = existing.clone();
        if (isUserDefinedId(declared.getId())) merged.setId(declared.getId());
        if (declared.getName() != null) merged.setName(declared.getName());
        if (declared.getReleases().getEnabled() != null)
            merged.getReleases().setEnabled(declared.getReleases().getEnabled());
        if (declared.getSnapshots().getEnabled() != null)
            merged.getSnapshots().setEnabled(declared.getSnapshots().getEnabled());
        return merged;
    }

    private boolean isUserDefinedId(String id) {
        return id != null && !id.startsWith("legio-plugin-repository-") && !id.startsWith("legio-repository-");
    }

    private void translateBuild(Model model, LegioDocument.Statement statement, String[] header, TranslationState state) {
        state.build = true;
        String kind = header.length == 2 ? header[1] : "jar";
        model.setPackaging("mavenPlugin".equals(kind) ? "maven-plugin" : kind.split("@", 2)[0]);

        for (LegioDocument.Statement child : statement.children()) {
            Assignment option = assignment(child);
            String value = toMavenValue(unliteral(option.value()));
            switch (option.name()) {
                case "goal" -> { /* The goal is declared by the Mojo annotation. */ }
                case "java" -> setCompilerOption(model, "release", "maven.compiler.release", value);
                case "parameters" -> setCompilerOption(model, "parameters", "maven.compiler.parameters", value);
                case "testModulePath" -> setPluginOption(model, "maven-surefire-plugin", "useModulePath", value);
                case "testJvm" -> setPluginOption(model, "maven-surefire-plugin", "argLine", value);
                case "main" -> setMainClass(model, kind, value);
                default -> throw syntax("Unknown build option '" + option.name() + "'", child);
            }
        }

        if (kind.contains("@uber")) enableShadePlugin(model);
    }

    private void setCompilerOption(Model model, String option, String property, String value) {
        model.getProperties().setProperty(property, value);
        setPluginOption(model, "maven-compiler-plugin", option, value);
    }

    private void setMainClass(Model model, String kind, String value) {
        if (kind.contains("@uber")) {
            Xpp3Dom transformer = shadeManifestTransformer(model);
            setChild(transformer, "mainClass", value);
        } else {
            Xpp3Dom manifest = child(child(pluginConfiguration(plugin(model, "maven-jar-plugin")), "archive"), "manifest");
            setChild(manifest, "mainClass", value);
        }
    }

    private void enableShadePlugin(Model model) {
        Plugin shade = plugin(model, "maven-shade-plugin");
        boolean alreadyBound = shade.getExecutions().stream().anyMatch(execution -> execution.getGoals().contains("shade"));
        if (alreadyBound) return;

        PluginExecution execution = new PluginExecution();
        execution.setId("legio-uber-jar");
        execution.setPhase("package");
        execution.addGoal("shade");
        shade.addExecution(execution);
    }

    private Xpp3Dom shadeManifestTransformer(Model model) {
        Xpp3Dom transformers = child(pluginConfiguration(plugin(model, "maven-shade-plugin")), "transformers");
        for (int index = 0; index < transformers.getChildCount(); index++) {
            Xpp3Dom transformer = transformers.getChild(index);
            if (MANIFEST_TRANSFORMER.equals(transformer.getAttribute("implementation"))) return transformer;
        }

        Xpp3Dom transformer = new Xpp3Dom("transformer");
        transformer.setAttribute("implementation", MANIFEST_TRANSFORMER);
        transformers.addChild(transformer);
        return transformer;
    }

    private Dependency dependency(LegioDocument.Statement statement) {
        String[] declaration = statement.text().split("\\s+@", 2);
        String[] coordinates = declaration[0].trim().split(":", -1);
        if (coordinates.length < 2 || coordinates.length > 3)
            throw syntax("Dependency must use group:artifact[:version]", statement);

        Dependency dependency = new Dependency();
        dependency.setGroupId(coordinates[0]);
        dependency.setArtifactId(coordinates[1]);
        if (coordinates.length == 3 && !coordinates[2].isBlank())
            dependency.setVersion(toMavenValue(unbracket(coordinates[2])));
        if (declaration.length == 2) applyDependencyMarkers(dependency, declaration[1]);
        return dependency;
    }

    private void applyDependencyMarkers(Dependency dependency, String markers) {
        for (String marker : markers.split("\\s+@")) {
            if (marker.startsWith("type=")) dependency.setType(marker.substring("type=".length()));
            else if (marker.equals("optional")) dependency.setOptional(true);
            else dependency.setScope(marker);
        }
    }

    private Repository repository(LegioDocument.Statement statement) {
        String[] declaration = statement.text().split("\\s+>\\s+", 2);
        String urlAndType = declaration[0];
        boolean pluginRepository = urlAndType.endsWith(" @plugin");
        String url = urlAndType.replace(" @plugin", "");

        Repository repository = new Repository();
        repository.setUrl(unliteral(url));
        if (declaration.length == 2) applyRepositoryOptions(repository, declaration[1], statement);
        if (repository.getId() == null) {
            String prefix = pluginRepository ? "legio-plugin-repository-" : "legio-repository-";
            repository.setId(prefix + Math.abs(repository.getUrl().hashCode()));
        }
        return repository;
    }

    private void applyRepositoryOptions(Repository repository, String options, LegioDocument.Statement statement) {
        for (String option : options.split("\\s*;\\s*")) {
            int equals = option.indexOf('=');
            if (equals < 1) throw syntax("Expected repository option assignment", statement);
            String name = option.substring(0, equals).trim();
            String value = unliteral(option.substring(equals + 1).trim());
            switch (name) {
                case "id" -> repository.setId(value);
                case "name" -> repository.setName(value);
                case "releases" -> repository.getReleases().setEnabled(value);
                case "snapshots" -> repository.getSnapshots().setEnabled(value);
                default -> throw syntax("Unknown repository option '" + name + "'", statement);
            }
        }
    }

    private void setProjectValue(Model model, String name, String value, LegioDocument.Statement statement) {
        switch (name) {
            case "name" -> model.setName(value);
            case "description" -> model.setDescription(value);
            case "url" -> model.setUrl(value);
            case "packaging" -> model.setPackaging(value);
            default -> throw syntax("Unknown project field '" + name + "'", statement);
        }
    }

    private void setPluginOption(Model model, String artifactId, String option, String value) {
        setChild(pluginConfiguration(plugin(model, artifactId)), option, value);
    }

    private Plugin plugin(Model model, String artifactId) {
        if (model.getBuild() == null) model.setBuild(new Build());
        return model.getBuild().getPlugins().stream()
            .filter(candidate -> artifactId.equals(candidate.getArtifactId()))
            .findFirst()
            .orElseGet(() -> {
                Plugin plugin = new Plugin();
                plugin.setGroupId(PLUGIN_GROUP);
                plugin.setArtifactId(artifactId);
                model.getBuild().addPlugin(plugin);
                return plugin;
            });
    }

    private Xpp3Dom pluginConfiguration(Plugin plugin) {
        Object configuration = plugin.getConfiguration();
        if (configuration instanceof Xpp3Dom dom) return dom;
        Xpp3Dom dom = new Xpp3Dom("configuration");
        plugin.setConfiguration(dom);
        return dom;
    }

    private Xpp3Dom child(Xpp3Dom parent, String name) {
        Xpp3Dom child = parent.getChild(name);
        if (child != null) return child;
        child = new Xpp3Dom(name);
        parent.addChild(child);
        return child;
    }

    private void setChild(Xpp3Dom parent, String name, String value) {
        child(parent, name).setValue(value);
    }

    private Assignment assignment(LegioDocument.Statement statement) {
        String text = statement.text();
        int equals = text.indexOf('=');
        if (equals < 1) throw syntax("Expected assignment", statement);
        return new Assignment(text.substring(0, equals).trim(), text.substring(equals + 1).trim());
    }

    private void validateProject(Model model) {
        if (model.getArtifactId() == null || model.getVersion() == null)
            throw new IllegalArgumentException("pom.legio must declare project groupId:artifactId:version");
        if (model.getPackaging() == null) model.setPackaging("jar");
    }

    private String toMavenValue(String value) {
        return value == null ? null : value.replaceAll("\\[([^]]+)]", "\\${$1}");
    }

    private String unbracket(String value) {
        return value.startsWith("[") && value.endsWith("]")
            ? "${" + value.substring(1, value.length() - 1) + "}"
            : value;
    }

    private String unliteral(String value) {
        if (value.length() < 2 || !value.startsWith("\"") || !value.endsWith("\"")) return value;
        return value.substring(1, value.length() - 1)
            .replace("\\\"", "\"").replace("\\\\", "\\").replace("\\n", "\n");
    }

    private IllegalArgumentException syntax(String message, LegioDocument.Statement statement) {
        return new IllegalArgumentException(message + " at line " + statement.line() + ": " + statement.text());
    }

    private static final class TranslationState {
        private boolean project;
        private boolean properties;
        private boolean dependencies;
        private boolean repositories;
        private boolean build;

        private void clearMissingSections(Model model) {
            if (!project) throw new IllegalArgumentException("pom.legio must declare project groupId:artifactId:version");
            if (!properties) model.getProperties().clear();
            if (!dependencies) model.getDependencies().clear();
            if (!repositories) {
                model.getRepositories().clear();
                model.getPluginRepositories().clear();
            }
            if (!build) model.setPackaging(null);
        }
    }

    private record Assignment(String name, String value) { }
}
