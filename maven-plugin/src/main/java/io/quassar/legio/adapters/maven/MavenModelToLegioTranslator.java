package io.quassar.legio.adapters.maven;

import org.apache.maven.model.Dependency;
import org.apache.maven.model.Model;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.Repository;
import org.apache.maven.model.RepositoryPolicy;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

final class MavenModelToLegioTranslator {
    String translate(Model model) {
        StringBuilder output = new StringBuilder();
        appendProject(output, model);
        appendProperties(output, model.getProperties());
        appendDependencies(output, model.getDependencies());
        appendRepositories(output, model);
        appendBuild(output, model);
        return output.toString();
    }

    private void appendProject(StringBuilder output, Model model) {
        output.append("project ").append(model.getGroupId()).append(':')
            .append(model.getArtifactId()).append(':').append(model.getVersion()).append('\n');
        append(output, "name", model.getName());
        append(output, "description", model.getDescription());
        append(output, "url", model.getUrl());
    }

    private void appendProperties(StringBuilder output, Properties properties) {
        List<String> names = properties.stringPropertyNames().stream()
            .filter(name -> !isCompilerProperty(name))
            .sorted()
            .toList();
        if (names.isEmpty()) return;

        output.append("\nproperties\n");
        for (String name : names)
            output.append("  ").append(name).append(" = ")
                .append(literal(toLegioValue(properties.getProperty(name)))).append('\n');
    }

    private boolean isCompilerProperty(String name) {
        return name.equals("maven.compiler.release") || name.equals("maven.compiler.parameters");
    }

    private void appendDependencies(StringBuilder output, List<Dependency> dependencies) {
        if (dependencies.isEmpty()) return;
        output.append("\ndependencies\n");
        for (Dependency dependency : dependencies) {
            output.append("  ").append(dependency.getGroupId()).append(':').append(dependency.getArtifactId());
            if (dependency.getVersion() != null) output.append(':').append(toLegioValue(dependency.getVersion()));
            if (dependency.getType() != null && !"jar".equals(dependency.getType()))
                output.append(" @type=").append(dependency.getType());
            if (dependency.getScope() != null && !"compile".equals(dependency.getScope()))
                output.append(" @").append(dependency.getScope());
            if (Boolean.TRUE.equals(dependency.isOptional())) output.append(" @optional");
            output.append('\n');
        }
    }

    private void appendRepositories(StringBuilder output, Model model) {
        List<RepositoryEntry> repositories = new ArrayList<>();
        model.getRepositories().forEach(repository -> repositories.add(new RepositoryEntry(repository, false)));
        model.getPluginRepositories().forEach(repository -> repositories.add(new RepositoryEntry(repository, true)));
        if (repositories.isEmpty()) return;

        output.append("\nrepositories\n");
        for (RepositoryEntry entry : repositories) appendRepository(output, entry);
    }

    private void appendRepository(StringBuilder output, RepositoryEntry entry) {
        Repository repository = entry.repository();
        output.append("  ").append(literal(repository.getUrl()));
        if (entry.plugin()) output.append(" @plugin");

        List<String> options = new ArrayList<>();
        if (isUserDefinedId(repository.getId())) options.add("id = " + literal(repository.getId()));
        if (repository.getName() != null && !repository.getName().isBlank())
            options.add("name = " + literal(repository.getName()));
        appendEnabledOption(options, "releases", repository.getReleases());
        appendEnabledOption(options, "snapshots", repository.getSnapshots());
        if (!options.isEmpty()) output.append(" > ").append(String.join(" ; ", options));
        output.append('\n');
    }

    private boolean isUserDefinedId(String id) {
        return id != null && !id.startsWith("legio-plugin-repository-") && !id.startsWith("legio-repository-");
    }

    private void appendEnabledOption(List<String> options, String name, RepositoryPolicy policy) {
        if (policy != null && policy.getEnabled() != null) options.add(name + " = " + policy.getEnabled());
    }

    private void appendBuild(StringBuilder output, Model model) {
        boolean uberJar = hasPlugin(model, "maven-shade-plugin");
        String packaging = model.getPackaging() == null ? "jar" : model.getPackaging();
        String type = "maven-plugin".equals(packaging) ? "mavenPlugin" : packaging + (uberJar ? "@uber" : "");
        output.append("\nbuild ").append(type).append('\n');

        String mainClass = shadeMainClass(model);
        if (mainClass == null) mainClass = jarMainClass(model);
        append(output, "main", mainClass);
        append(output, "java", propertyOrPlugin(model, "maven.compiler.release", "maven-compiler-plugin", "release"));
        append(output, "parameters", propertyOrPlugin(model, "maven.compiler.parameters", "maven-compiler-plugin", "parameters"));

        Xpp3Dom surefire = pluginConfiguration(model, "maven-surefire-plugin");
        append(output, "testModulePath", childValue(surefire, "useModulePath"));
        append(output, "testJvm", childValue(surefire, "argLine"));
    }

    private boolean hasPlugin(Model model, String artifactId) {
        return model.getBuild() != null && model.getBuild().getPlugins().stream()
            .anyMatch(plugin -> artifactId.equals(plugin.getArtifactId()));
    }

    private Xpp3Dom pluginConfiguration(Model model, String artifactId) {
        if (model.getBuild() == null) return null;
        return model.getBuild().getPlugins().stream()
            .filter(plugin -> artifactId.equals(plugin.getArtifactId()))
            .map(Plugin::getConfiguration)
            .filter(Xpp3Dom.class::isInstance)
            .map(Xpp3Dom.class::cast)
            .findFirst().orElse(null);
    }

    private String propertyOrPlugin(Model model, String property, String plugin, String parameter) {
        String value = model.getProperties().getProperty(property);
        return value == null ? childValue(pluginConfiguration(model, plugin), parameter) : value;
    }

    private String jarMainClass(Model model) {
        Xpp3Dom configuration = pluginConfiguration(model, "maven-jar-plugin");
        Xpp3Dom archive = child(configuration, "archive");
        Xpp3Dom manifest = child(archive, "manifest");
        return childValue(manifest, "mainClass");
    }

    private String shadeMainClass(Model model) {
        Xpp3Dom configuration = pluginConfiguration(model, "maven-shade-plugin");
        Xpp3Dom transformers = child(configuration, "transformers");
        if (transformers == null) return null;
        for (int index = 0; index < transformers.getChildCount(); index++) {
            Xpp3Dom transformer = transformers.getChild(index);
            if (isManifestTransformer(transformer)) return childValue(transformer, "mainClass");
        }
        return null;
    }

    private boolean isManifestTransformer(Xpp3Dom transformer) {
        return "org.apache.maven.plugins.shade.resource.ManifestResourceTransformer"
            .equals(transformer.getAttribute("implementation"));
    }

    private String childValue(Xpp3Dom parent, String name) {
        Xpp3Dom child = parent == null ? null : parent.getChild(name);
        return child == null ? null : child.getValue();
    }

    private Xpp3Dom child(Xpp3Dom parent, String name) {
        return parent == null ? null : parent.getChild(name);
    }

    private void append(StringBuilder output, String name, String value) {
        if (value != null && !value.isBlank())
            output.append("  ").append(name).append(" = ").append(literal(toLegioValue(value))).append('\n');
    }

    private String toLegioValue(String value) {
        return value == null ? null : value.replaceAll("\\$\\{([^}]+)}", "[$1]");
    }

    private String literal(String value) {
        if (value == null) return "\"\"";
        if (value.matches("[A-Za-z0-9_./:${}-]+") || value.matches("\\[[A-Za-z0-9_.-]+\\]")) return value;
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    private record RepositoryEntry(Repository repository, boolean plugin) { }
}
