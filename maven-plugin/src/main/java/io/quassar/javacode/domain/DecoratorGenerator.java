package io.quassar.javacode.domain;

import io.quassar.javacode.ports.SourceTemplates;

import io.quassar.javacode.model.JavaCode;
import io.quassar.javacode.model.DecoratorOutput;
import io.quassar.metamodel.model.ResolvedMetamodel;
import io.quassar.metamodel.model.PropertyDefinition;
import io.quassar.metamodel.model.MetamodelType;
import io.quassar.metamodel.model.PropertyType;
import io.quassar.metamodel.model.PropertyType.Kind;
import io.quassar.metamodel.model.TypeDefinition;
import io.quassar.metamodel.model.Composition;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class DecoratorGenerator {
	private final SourceTemplates templates;

	public DecoratorGenerator(SourceTemplates templates) {
		this.templates = templates;
	}
	private static final String VALUE = "io.quassar.reader.model.Value";
	private static final String MOGRAM = "io.quassar.reader.model.Mogram";
	private static final String MODEL = "io.quassar.reader.model.Model";
	private static final String NODE = "io.quassar.reader.model.Node";
	private static final String RESOURCE = "io.quassar.reader.model.Resource";
	private static final String SUPPORT = "io.quassar.reader.domain.NodeSupport";
	private static final String SCHEMA = "ModelTypes";
	private static final String MODEL_TYPES = SCHEMA + ".TYPES";
	private static final Set<String> RESERVED_TYPES = Set.of("Node", "NodeSupport", SCHEMA, "MogramTypes", "GenericNode", "MogramFrame", "ModelFrame", "Slot", "Getter", "ValueSlot");
	private static final Set<String> RESERVED_METHODS = Set.of("mogram", "model", "identifier", "isNull", "isNotNull", "types", "modelTypes", "as", "wrap", "frameView", "frameIdentity", "frameParent", "frameTypes", "frameSlots", "getClass",
		"hashCode", "toString", "equals", "clone", "finalize", "wait", "notify", "notifyAll");

	public List<JavaCode> generate(ResolvedMetamodel metamodel, DecoratorOutput output) {
		var types = metamodel.types();
		var facets = metamodel.facets();
		var enclosingTypes = metamodel.scopes();
		var subtypeParents = metamodel.parents();
		String packageName = output.packageName();
		String modelName = output.modelName();
		JavaNames names = new JavaNames(RESERVED_TYPES);
		String facadeName = names.claim(modelClassName(modelName));
		Set<String> exposedFacets = new HashSet<>(enclosingTypes.keySet());
		exposedFacets.addAll(enclosingTypes.values());
		List<TypeDefinition> declarations = Stream.concat(types.stream(), facets.stream()).toList();
		for (TypeDefinition declaration : declarations) {
			exposedFacets.addAll(declaration.facets());
			addTargets(exposedFacets, declaration);
		}

		List<TypeDefinition> decorators = Stream.concat(types.stream(),
			facets.stream().filter(facet -> exposedFacets.contains(facet.type()))).toList();
		Map<String, String> classNames = new LinkedHashMap<>();
		for (TypeDefinition type : decorators) {
			if (enclosingTypes.containsKey(type.type())) continue;
			classNames.put(type.type(), names.claim(JavaNames.className(type.type())));
		}
		Map<String, List<TypeDefinition>> nested = decorators.stream()
			.filter(type -> enclosingTypes.containsKey(type.type()))
			.sorted(Comparator.comparingInt((TypeDefinition type) -> type.type().split("\\.").length).thenComparing(TypeDefinition::type))
			.collect(Collectors.groupingBy(type -> enclosingTypes.get(type.type()), LinkedHashMap::new, Collectors.toList()));
		Set<String> topLevel = new HashSet<>(classNames.values());
		topLevel.add(facadeName);
		Set<String> nestedNames = new HashSet<>();
		nested.forEach((owner, children) -> {
			String parent = classNames.get(owner);
			Set<String> reserved = new HashSet<>(RESERVED_TYPES);
			reserved.addAll(Arrays.asList(parent.split("\\.")));
			if (packageName.isEmpty()) reserved.addAll(topLevel);
			JavaNames scoped = new JavaNames(reserved);
			for (TypeDefinition child : children) {
				String name = scoped.claim(JavaNames.className(simpleName(child.type())));
				nestedNames.add(name);
				classNames.put(child.type(), parent + "." + name);
			}
		});

		Map<String, Map<PropertyDefinition, String>> enums = new LinkedHashMap<>();
		for (TypeDefinition type : decorators) {
			Map<PropertyDefinition, String> namesForType = enumNames(type, classNames, nested, packageName.isEmpty() ? topLevel : Set.of());
			enums.put(type.type(), namesForType);
			nestedNames.addAll(namesForType.values());
		}
		Map<String, String> targets = new LinkedHashMap<>();
		classNames.forEach((type, name) -> targets.put(type, referenceName(name, packageName, nestedNames)));
		Map<String, String> classes = new LinkedHashMap<>();
		for (TypeDefinition type : types) classes.put(type.type(), targets.get(type.type()));
		Map<String, List<String>> subtypes = descendants(subtypeParents);
		List<JavaCode> code = new ArrayList<>();
		code.add(decoratorBase(packageName, targets, declarations, metamodel.declarations()));
		code.add(modelDecorator(types, packageName, facadeName, classes, metamodel.dsl()));
		var conversions = conversions(decorators, subtypeParents, subtypes);
		var definitions = decorators.stream().collect(Collectors.toMap(TypeDefinition::type, type -> type));
		var layout = new DecoratorLayout(classNames, targets, nested, subtypes, enums, subtypeParents, conversions, definitions, new LinkedHashMap<>());
		for (TypeDefinition type : decorators) {
			if (enclosingTypes.containsKey(type.type())) continue;
			code.add(new JavaCode(packageName, classNames.get(type.type()),
				render(type, layout, targets.getOrDefault(subtypeParents.get(type.type()), NODE), false)));
		}
		topLevel.addAll(nestedNames);
		return code.stream().map(source -> JavaImports.format(source, topLevel)).toList();
	}

	private Map<String, List<String>> descendants(Map<String, String> parents) {
		Map<String, List<String>> descendants = new LinkedHashMap<>();
		for (String subtype : parents.keySet().stream().sorted().toList())
			for (String parent = parents.get(subtype); parent != null; parent = parents.get(parent))
				descendants.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(subtype);
		return descendants;
	}

	private String referenceName(String name, String packageName, Set<String> nestedNames) {
		int separator = name.indexOf('.');
		String topLevel = separator < 0 ? name : name.substring(0, separator);
		return nestedNames.contains(topLevel) ? packageName + "." + name : name;
	}

	private void addTargets(Set<String> targets, TypeDefinition type) {
		for (PropertyDefinition property : type.properties()) targets.addAll(property.referenceTypes());
		for (Composition child : type.children()) targets.add(child.type());
	}

	public static String modelClassName(String modelName) {
		return new JavaNames(RESERVED_TYPES).claim(JavaNames.className(modelName));
	}

	private JavaCode modelDecorator(List<TypeDefinition> types, String packageName, String name,
			Map<String, String> classes, Optional<String> dsl) {
		StringBuilder source = new StringBuilder();
		String load = dsl.isPresent() ? "loadForDsl(source, DSL)" : "load(source)";
		for (String sourceType : List.of("java.nio.file.Path", "java.net.URL", "java.net.URI"))
			source.append(templates.render("load", Map.of("name", name, "sourceType", sourceType, "load", load)));
		JavaNames methods = new JavaNames(RESERVED_METHODS);
		methods.claim("resourceNames");
		methods.claim("resources");
		for (TypeDefinition type : types) {
			if (!type.root()) continue;
			String decorator = classes.get(type.type());
			boolean single = type.rootCardinality().isSingle();
			String getter = memberName(methods, type.type(), single);
			String filter = ".where(mogram -> " + MODEL_TYPES + ".matches(mogram.type(), " + literal(type.type()) + "))";
			if (single)
				source.append(method(decorator, getter, "new " + decorator + "(model.roots()" + filter + ".first(), model)"));
			else source.append(collectionMethod(decorator, getter, "model.roots()" + filter + ".stream()"));
		}
		return new JavaCode(packageName, name, templates.render("model", Map.of(
			"name", name, "modelType", MODEL, "methods", source.toString(),
			"dsl", dsl.map(value -> "\tprivate static final java.lang.String DSL = " + literal(value) + ";\n").orElse(""))));
	}

	private String render(TypeDefinition type, DecoratorLayout layout, String base, boolean isNested) {
		StringBuilder source = new StringBuilder();
		Map<String, String> classes = layout.references();
		Map<PropertyDefinition, String> enums = layout.enums().get(type.type());
		List<String> descendants = layout.subtypes().getOrDefault(type.type(), List.of());
		Accessors accessors = accessors(type, layout);
		source.append(accessors.conversions());
		for (PropertyDefinition property : type.properties()) {
			String getter = accessors.properties().get(property);
			String enumName = enums.get(property);
			if (enumName == null) source.append(method(returnType(property, classes), getter, expression(property, classes)));
			else source.append(enumGetter(property, getter, enumName));
		}

		for (Composition composition : type.children()) {
			String child = composition.type();
			String decorator = classes.get(child);
			if (decorator == null) throw new IllegalArgumentException("Unknown component " + child + " in " + type.type());
			boolean single = composition.cardinality().isSingle();
			String getter = accessors.children().get(composition);
			String match = MODEL_TYPES + ".matches(" + MODEL_TYPES + ".resolve(child.type(), " + literal(type.type()) + "), " + literal(child) + ")";
			String stream = "mogram.children().stream()\n\t.filter(child -> " + match + ")";
			if (single)
				source.append(method(decorator, getter, "new " + decorator + "(" + stream
					+ ".findFirst().orElse(" + MOGRAM + ".NULL), model)"));
			else source.append(collectionMethod(decorator, getter, stream));
		}
		enums.forEach((property, name) -> source.append(enumDeclaration(property, name)));
		for (TypeDefinition child : layout.nested().getOrDefault(type.type(), List.of())) {
			String childBase = classes.getOrDefault(layout.parents().get(child.type()), NODE);
			String declaration = render(child, layout, childBase, true);
			source.append('\n').append(declaration.lines()
				.map(line -> line.isEmpty() ? line : "\t" + line)
				.collect(Collectors.joining("\n", "", "\n")));
		}
		String modifier = isNested ? "static " : "";
		if (descendants.isEmpty()) modifier += "final ";
		return templates.render("mogram", Map.of(
			"name", simpleName(layout.classNames().get(type.type())), "modifier", modifier,
			"base", base, "mogramType", MOGRAM, "modelType", MODEL, "methods", source.toString(),
			"typeName", literal(type.type())));
	}

	private Map<String, Map<String, String>> conversions(List<TypeDefinition> types, Map<String, String> parents,
			Map<String, List<String>> descendants) {
		Map<String, TypeDefinition> declarations = types.stream().collect(Collectors.toMap(TypeDefinition::type, type -> type));
		Map<String, Map<String, String>> conversions = new LinkedHashMap<>();
		for (TypeDefinition type : types) conversions(type, declarations, parents, descendants, conversions);
		return conversions;
	}

	private Map<String, String> conversions(TypeDefinition type, Map<String, TypeDefinition> declarations,
			Map<String, String> parents, Map<String, List<String>> descendants,
			Map<String, Map<String, String>> conversions) {
		if (conversions.containsKey(type.type())) return conversions.get(type.type());
		Map<String, String> names = new LinkedHashMap<>();
		TypeDefinition parent = declarations.get(parents.get(type.type()));
		if (parent != null) names.putAll(conversions(parent, declarations, parents, descendants, conversions));
		Set<String> targets = new LinkedHashSet<>(descendants.getOrDefault(type.type(), List.of()));
		for (String facet : type.facets()) {
			targets.add(facet);
			targets.addAll(descendants.getOrDefault(facet, List.of()));
		}
		for (String target : targets) {
			if (names.containsValue(target)) continue;
			String suffix = JavaNames.className(simpleName(target));
			if (names.containsKey(suffix)) suffix = JavaNames.className(target);
			names.put(suffix, target);
		}
		conversions.put(type.type(), names);
		return names;
	}

	private String conversions(TypeDefinition type, DecoratorLayout layout, JavaNames methods) {
		StringBuilder source = new StringBuilder();
		Map<String, String> inherited = layout.conversions().getOrDefault(layout.parents().get(type.type()), Map.of());
		for (var conversion : layout.conversions().get(type.type()).entrySet()) {
			String check = methods.claim("is" + conversion.getKey());
			String cast = methods.claim("as" + conversion.getKey());
			if (inherited.containsValue(conversion.getValue())) continue;
			String target = layout.references().get(conversion.getValue());
			source.append(method("boolean", check, "is(" + target + ".class)"));
			source.append(method(target, cast, "as(" + target + ".class)"));
		}
		return source.toString();
	}

	private Accessors accessors(TypeDefinition type, DecoratorLayout layout) {
		if (layout.accessors().containsKey(type.type())) return layout.accessors().get(type.type());
		TypeDefinition parent = layout.definitions().get(layout.parents().get(type.type()));
		JavaNames names = parent == null ? new JavaNames(RESERVED_METHODS) : new JavaNames(accessors(parent, layout).names());
		String conversions = conversions(type, layout, names);
		Map<PropertyDefinition, String> properties = new LinkedHashMap<>();
		for (PropertyDefinition property : type.properties())
			properties.put(property, names.claim(JavaNames.methodName(property.suggestedName())));
		Map<Composition, String> children = new LinkedHashMap<>();
		for (Composition child : type.children())
			children.put(child, memberName(names, simpleName(child.type()), child.cardinality().isSingle()));
		Accessors result = new Accessors(names, conversions, properties, children);
		layout.accessors().put(type.type(), result);
		return result;
	}

	private record Accessors(JavaNames names, String conversions, Map<PropertyDefinition, String> properties,
			Map<Composition, String> children) {
	}

	private record DecoratorLayout(Map<String, String> classNames, Map<String, String> references,
			Map<String, List<TypeDefinition>> nested, Map<String, List<String>> subtypes,
			Map<String, Map<PropertyDefinition, String>> enums, Map<String, String> parents,
			Map<String, Map<String, String>> conversions, Map<String, TypeDefinition> definitions, Map<String, Accessors> accessors) {
	}

	private Map<PropertyDefinition, String> enumNames(TypeDefinition type, Map<String, String> classes,
			Map<String, List<TypeDefinition>> nested, Set<String> topLevel) {
		Set<String> reserved = new HashSet<>(RESERVED_TYPES);
		reserved.addAll(topLevel);
		reserved.addAll(Arrays.asList(classes.get(type.type()).split("\\.")));
		for (TypeDefinition child : nested.getOrDefault(type.type(), List.of()))
			reserved.add(simpleName(classes.get(child.type())));
		JavaNames names = new JavaNames(reserved);
		Map<PropertyDefinition, String> enums = new LinkedHashMap<>();
		for (PropertyDefinition property : type.properties())
			if (!property.constraints().isEmpty() && (property.declaredType().equals("word") || property.declaredType().startsWith("word[")))
				enums.put(property, names.claim(JavaNames.className(property.suggestedName())));
		return enums;
	}

	private String enumGetter(PropertyDefinition property, String getter, String enumName) {
		String value = propertyValue(property);
		if (property.type().kind() == Kind.SEQUENCE)
			return method("java.util.List<" + enumName + ">", getter,
				SUPPORT + ".values(" + value + ").stream().map(item -> " + enumName + ".from(" + SUPPORT + ".word(item))).toList()");
		String token = SUPPORT + ".word(" + value + ")";
		if (property.hasDefault())
			token = missingProperty(property) + " ? " + literal(property.defaultValue()) + " : " + token;
		return method(enumName, getter, "mogram.isNull() ? null : " + enumName + ".from(" + token + ")");
	}

	private String enumDeclaration(PropertyDefinition property, String enumName) {
		JavaNames constants = new JavaNames(Set.of());
		Map<String, String> options = new LinkedHashMap<>();
		for (String option : property.constraints())
			options.computeIfAbsent(option, word -> constants.claim(JavaNames.className(word)));
		String cases = options.entrySet().stream()
			.map(option -> "\t\t\t\tcase " + literal(option.getKey()) + " -> " + option.getValue() + ";\n")
			.collect(Collectors.joining());
		return templates.render("enum", Map.of("name", enumName, "constants", String.join(", ", options.values()), "cases", cases));
	}

	private String simpleName(String name) {
		return name.substring(name.lastIndexOf('.') + 1);
	}

	private String memberName(JavaNames methods, String type, boolean single) {
		String name = JavaNames.methodName(type);
		return methods.claim(single ? name : JavaNames.plural(name));
	}

	private String collectionMethod(String decorator, String getter, String stream) {
		return method("java.util.List<" + decorator + ">", getter, stream
			+ "\n\t.map(mogram -> new " + decorator + "(mogram, model))\n\t.toList()");
	}

	private JavaCode decoratorBase(String packageName, Map<String, String> classes,
			List<TypeDefinition> types, List<MetamodelType> metamodelTypes) {
		Map<String, TypeDefinition> definitions = types.stream().collect(Collectors.toMap(TypeDefinition::type, type -> type));
		String hierarchy = metamodelTypes.stream().sorted(Comparator.comparing(MetamodelType::name))
			.map(type -> {
				String children = definitions.get(type.name()).children().stream().map(Composition::type)
					.map(this::literal).collect(Collectors.joining(", "));
				return "\t\tnew io.quassar.reader.domain.NodeSupport.Type(" + literal(type.name()) + ", "
					+ literal(type.parent()) + ", " + literal(type.scope()) + ", " + type.isFacet()
					+ ", java.util.List.of(" + children + "), java.util.List.of("
					+ type.properties().stream().map(property -> "new " + SUPPORT + ".PropertyDefinition("
						+ literal(property.suggestedName()) + ", " + literal(property.declaredType()) + ", "
						+ (property.type().kind() == Kind.SEQUENCE) + ", " + literal(property.defaultValue()) + ")")
						.collect(Collectors.joining(", "))
					+ "), " + classes.get(type.name()) + ".class)";
			}).collect(Collectors.joining(",\n", "\n", "\n\t"));
		return new JavaCode(packageName, SCHEMA, templates.render("decorator", Map.of("hierarchy", hierarchy)));
	}

    private String missingProperty(PropertyDefinition property) {
        return property.name() == null
                ? "mogram.properties().stream().filter(property -> property.name() == null).count() <= " + property.position()
                : "!hasProperty(" + literal(property.name()) + ")";
    }

	private String propertyValue(PropertyDefinition property) {
		return property.name() == null
			? "mogram.properties().stream().filter(property -> property.name() == null)"
				+ ".skip(" + property.position() + ").findFirst().map(io.quassar.reader.model.Property::value)"
				+ ".orElse(new " + VALUE + ".Empty())"
			: "property(" + literal(property.name()) + ")";
	}

	private String expression(PropertyDefinition property, Map<String, String> classes) {
		String value = propertyValue(property);
		PropertyType type = property.type();
		if (declaredScalar(property).equals("resource")) {
			if (type.kind() != Kind.SEQUENCE) return "model.resource(" + value + ")";
			return SUPPORT + ".values(" + value + ").stream().map(model::resource).filter(java.util.Objects::nonNull).toList()";
		}
		if (type.kind() == Kind.REFERENCE) return wrapReference(value, property, classes);
		if (type.kind() != Kind.SEQUENCE)
			return value + (isInteger(property) ? ".asNumber().intValueExact()" : accessor(type.kind()));
		String expression = SUPPORT + ".values(" + value + ")";
		if (type.element() == Kind.REFERENCE)
			return expression + ".stream().map(value -> " + wrapReference("value", property, classes) + ").toList()";
		if (isInteger(property))
			return expression + ".stream().map(item -> item.asNumber().intValueExact()).toList()";
		String accessor = accessor(type.element());
		if (accessor.isEmpty()) return expression;
		return expression + ".stream().map(" + VALUE + "::" + accessor.substring(1, accessor.length() - 2) + ").toList()";
	}

	private String wrapReference(String value, PropertyDefinition property, Map<String, String> classes) {
		String target = referenceType(property, classes);
		String mogram = "model.get(" + value + ", mogram)";
		return target.equals(NODE) ? MODEL_TYPES + ".of(" + mogram + ", model)"
			: "new " + target + "(" + mogram + ", model)";
	}

	private String returnType(PropertyDefinition property, Map<String, String> classes) {
		PropertyType type = property.type();
		if (declaredScalar(property).equals("resource"))
			return type.kind() == Kind.SEQUENCE ? "java.util.List<" + RESOURCE + ">" : RESOURCE;
		if (type.kind() == Kind.REFERENCE) return referenceType(property, classes);
		if (isInteger(property)) return type.kind() == Kind.SEQUENCE ? "java.util.List<java.lang.Integer>" : "int";
		if (type.kind() != Kind.SEQUENCE) return scalarType(type.kind(), false);
		String element = type.element() == Kind.REFERENCE ? referenceType(property, classes) : scalarType(type.element(), true);
		return "java.util.List<" + element + ">";
	}

	private boolean isInteger(PropertyDefinition property) {
		String scalar = declaredScalar(property);
		return scalar.equals("int") || scalar.equals("integer");
	}

	private String declaredScalar(PropertyDefinition property) {
		String declaration = property.declaredType();
		int bracket = declaration.indexOf('[');
		return bracket < 0 ? declaration : declaration.substring(0, bracket);
	}

	private String referenceType(PropertyDefinition property, Map<String, String> classes) {
		return property.referenceTypes().size() == 1 ? classes.getOrDefault(property.referenceTypes().get(0), NODE) : NODE;
	}

	private String scalarType(Kind kind, boolean boxed) {
		return switch (kind) {
			case STRING -> "java.lang.String";
			case NUMBER -> "java.math.BigDecimal";
			case BOOLEAN -> boxed ? "java.lang.Boolean" : "boolean";
			case LAMBDA -> VALUE + ".Lambda";
			default -> VALUE;
		};
	}

	private String accessor(Kind kind) {
		return switch (kind) {
			case STRING -> ".asString()";
			case NUMBER -> ".asNumber()";
			case BOOLEAN -> ".asBoolean()";
			case LAMBDA -> ".asLambda()";
			default -> "";
		};
	}

	private String method(String type, String name, String expression) {
		return templates.render("method", Map.of("type", type, "name", name, "expression", expression));
	}

	private String literal(String value) {
		return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
			.replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
	}
}
