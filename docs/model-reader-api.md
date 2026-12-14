# Model Reader API

Load models written in your Tara DSL and query them from Java. The reader needs Java 17 or later.

## Add the dependency for standalone use

Add the dependency below **only if your project does not use the Quassar Maven plugin**. With `<extensions>true</extensions>`, the plugin adds `model-reader` to your project automatically. [Quassar Maven plugin setup](../README.md#use-your-models-from-java)

```xml
<dependency>
	<groupId>io.quassar</groupId>
	<artifactId>model-reader</artifactId>
	<version>1.2.0</version>
</dependency>
```

## Create a model in Quassar

Create the [sample model (M1)](sample-m1-model.md) and use its download URL in the Java examples.

## Load the model and follow a reference

```java
import io.quassar.reader.Models;
import java.net.URI;

public class WorkflowExample {
	public static void main(String[] args) throws Exception {
		var model = Models.load(URI.create("https://quassar.io/models/[code]"));
		var workflow = model.get("OrderFulfillment");
		var step = model.get("OrderFulfillment.Confirm");
		var action = model.get(step.property("action"), step);

		System.out.println(workflow.identifier());
		System.out.println(action.property("name").asString());
	}
}
```

This prints `OrderFulfillment` and `Send confirmation`. Passing `step` as context lets the reader resolve references relative to the step before looking from the root. Use `model.get(value)` when the reference is already rooted.

## Anonymous identifiers

When a mogram has no explicit identifier, the reader assigns an identifier such as `Step7a3f09c2e418`: the local type name immediately followed by a twelve-character hash-derived suffix that starts with a decimal digit and continues with lowercase hexadecimal characters. The suffix is derived from its content, children and declaration context. Reading the same model again produces the same IDs. Identical anonymous siblings get different IDs through their occurrence within that context. Within an unchanged parent context, inserting a sibling with different content does not change those IDs. Changing an anonymous parent's content also changes the declaration context of its descendants. If a generated name is already occupied, the reader adds characters until it is unique, including against explicit identifiers.

Comments, formatting and named-property order do not affect the generated name. The fingerprint uses values written in M1 before applying M2 defaults. It preserves child order and reference paths without following reference targets. Explicit identifiers remain unchanged, and existing paths through anonymous parents continue to work. Use `mogram.anonymous()` to check whether the identifier was omitted in M1; `model.get(mogram.identifier())` can retrieve that mogram by its generated name. `Mogram.NULL` keeps an empty identifier.

## Find and navigate mograms

Use an identifier path when you know the exact object. Use a query when you want to filter or navigate.

```java
var step = model.get("OrderFulfillment.Confirm");
var parent = model.parentOf(step);

var workflows = model.roots().type("Workflow").list();
var steps = model.select(workflow).children().type("Step").list();
var allSteps = model.select(workflow).descendants().type("Step").list();
```

`model.roots()` starts at the top level, `model.select()` starts with every mogram, and `model.select(workflow)` starts with one mogram. Add filters such as `type("Step")`, `facet("Scheduled")`, or `withProperty("action")`. Finish with `list()`, `stream()`, `first()`, `count()`, or `isEmpty()`. Queries return new selections and their result lists are immutable.

## Read values and handle missing data

Use a typed accessor for the property you expect.

```java
import io.quassar.reader.model.Value;

var timeout = step.property("timeoutSeconds").asNumber();
var enabled = step.property("enabled").asBoolean();
var fallbackPaths = step.property("fallbackActions").asSequence().stream()
	.map(Value::asReference)
	.toList();

if (step.property("schedule").isEmpty()) {
	System.out.println("Schedule unavailable");
}
```

| Value | Check | Read |
| --- | --- | --- |
| Text | `isString()` | `asString()` |
| Number | `isNumber()` | `asNumber()` returns a `BigDecimal` |
| Boolean | `isBoolean()` | `asBoolean()` |
| Reference | `isReference()` | `asReference()` returns the path |
| Sequence | `isSequence()` | `asSequence()` returns an immutable list |

A missing property returns `Value.Empty`. Typed accessors return an empty string, zero, `false`, or an empty list when the value has a different type. Use the checks when you need to distinguish a missing value from a real zero or empty string.

A missing mogram, an unresolved reference, the parent of a root mogram, and `first()` on an empty query return `Mogram.NULL`. Check the result with `isNull()`.

## Read lambda declarations

Lambda values use the existing Tara input format:

```tara
Calculation example
    function = (amount, rate = 2) -> amount * rate + self.offset
```

```java
var lambda = model.get("example").property("function").asLambda();
var parameters = lambda.parameters();
var expression = lambda.expression();
if (expression instanceof io.quassar.reader.model.LambdaExpression.Binary binary) {
    var operator = binary.operator(); // ADD
    var left = binary.left();         // MULTIPLY subtree
    var right = binary.right();       // SELF offset
}
```

`Value.Lambda` stores ordered parameters and their literal defaults, the original
source, the body and an immutable `LambdaExpression` tree. A parameter without a
default contains `Value.Empty`; `hasDefault()` distinguishes it from zero or
`false`. `asLambda()` returns `null` for a missing or different value type.

Tree nodes distinguish numbers (preserving their exact source spelling), booleans,
parameters (name and index), constants, `self` properties, unary operators, binary
operators and function calls. `children()` returns ordered operands or arguments.
Power is right associative; postfix factorial binds before power, and power before
unary signs. `*`, `×` and `@` produce `MULTIPLY`, `CROSS_PRODUCT` and
`MATRIX_PRODUCT` respectively.

The SDK keeps `::` as `COMPOSE` with its left and right operands. It maps
`:` and `/` to `DIVIDE`, and `:=` and `==` to `EQUAL`. It distinguishes
`gt`, `lt`, `get`, `let`, `!=`, `&&`, `||` and prefix `!` in the tree.

The reader parses the one-line formula without executing it or checking numeric
domains, operand or captured property types. Semantic validation stays
in Tara. Parameters and results have no declared types. The tree preserves names
like `ops` in `() -> ops ^ 2` and paths like `self.wx.size` as
`LambdaExpression.Reference` nodes with a `path()` accessor. Direct captures
like `self.wx` retain the `LambdaExpression.Self` node.
Inline lambda parameter contracts (`lambda:{...}`) are rejected. Declare
`def lambda function` or `def lambda[] functions`, and express contracts using
Tara concept constraints with `parameters`, `hasDefault` and `defaultValue`.
The reader preserves each lambda's ordered parameters, defaults and expression
tree; it does not evaluate concept constraints or execute lambda bodies.

For a zero-argument lambda, an assignment like `formula = ops ^ 2` or a default
like `def lambda formula = 42` can omit `() ->`. Supply the metamodel when reading
a model with this syntax so the reader can distinguish shorthand lambdas from
other values. Use explicit arrows for semicolon-separated lambda lists.

Calls to other lambda properties are also read directly from Tara text:

```tara
Calculation example
    function = (x) -> Operations.square(self.square(x))
```

For a `LambdaExpression.Call`, `function()` is the complete symbolic target path
and `arguments()` contains its ordered argument trees. Paths such as
`self.operations.square` are preserved as written (without whitespace). The reader
does not execute the call, expand the callee body or choose a model instance for a
concept name. Tara validates call targets against concept/property declarations.

Lambda lists use `;` between functions, for example:

```tara
Calculation example
    functions = (x) -> x * 2; (x, y = 1) -> x + y; () -> pi
```

The reader returns an ordered `Value.Sequence` of `Value.Lambda` objects. For a
single function, the ordinary scalar value is retained until M2 cardinality shapes
it into a list. A generated `lambda[]` getter returns `List<Value.Lambda>` for
both forms. List defaults are read from the same M2 Tara text. A semicolon followed
by a new assignment keeps its existing statement-separator meaning. Each lambda
and the list assignment must fit on one physical line.

## Inline declarations and ownership

Tara instance declarations may share a physical line:

```tara
A a; B b; C c
Container parent > A(value=1) a; B(value=2) b; C(value=3) c
```

`;` separates statements at the current level. `>` enters the preceding node's
body; it is not closed by a semicolon. Subsequent physical indentation selects
the appropriate ancestor, including after several inline levels:

```tara
Container parent > Group group > A a; B b
        C c
            D d
    E e
```

Here `a`, `b` and `c` belong to `group`, `d` belongs to `c`, and `e` belongs to
`parent`. Constructor arguments and lambda lists retain their existing comma
and semicolon handling. M2 ownership and type validation remain Tara's role.

## Load from files, URLs, or text

Use `Models.create` for model text and `Models.load` for local files, folders, ZIP archives, and URLs.

```java
import java.nio.file.Path;

var fromText = Models.create("Workflow OrderFulfillment");
var fromFile = Models.load(Path.of("workflows.tara"));
var fromFolder = Models.load(Path.of("m1"));
var fromZip = Models.load(Path.of("workflows.zip"));
var fromUrl = Models.load(URI.create("https://quassar.io/models/[code]"));
var bundled = Models.load(WorkflowExample.class.getResource("/workflows.tara"));
```

Replace `[code]` with your M1 model code. A folder or ZIP can contain several Tara files. The reader combines them so references can cross file boundaries. For typed accessors such as `step.label()`, see the [Generated Model API](generated-model-api.md).

Use `model.resources()` to list the bundled resources or `model.resource("icons/logo.svg")` to get one by name. Each `Resource` has a `name()` relative to `resources/` and a `bytes()` method that returns a copy of its contents. A missing file raises `FileNotFoundException`.

## Load a release

Use `ModelRelease` when you also need metadata, resources, or authenticated downloads.

```java
var release = io.quassar.reader.ModelRelease.open(Path.of("release.zip"));
var model = release.model();
var metadata = release.metadata();
byte[] logo = release.resource("icons/logo.svg").bytes();
var downloaded = io.quassar.reader.ModelRelease.download(url, token);
```

Releases are read in memory without extracting files. Model files under `views/` are combined; files under `resources/` remain resources even when their extension is `.tara`. Authenticated downloads do not follow redirects.

## Resolve defaults from M2

Pass the metamodel to resolve defaults alongside the values supplied in M1.

```java
var effective = Models.create(modelText, metamodelText);
var fromFile = Models.load(Path.of("main.tara"), metamodelText);
var resolver = new io.quassar.reader.domain.EffectiveValueResolver(metamodelText);
var another = resolver.resolve(Models.create(otherModelText));
var release = io.quassar.reader.ModelRelease.open(Path.of("release.zip")).withDefaults(resolver);
```

Explicit values take precedence over defaults, including `false`, `0`, `""` and `empty`. Explicit lists replace default lists. The closest ancestor supplies inherited defaults; a child property declaration replaces the inherited definition. Applied facets contribute defaults as well. Each property exposes `origin()` (`EXPLICIT` or `DEFAULT`). Resolution returns a new model and leaves the input untouched, so retain the original model when saving only explicit values.

The resolver does not execute semantic constraints or validate cardinalities. Compilation and validation remain backend responsibilities.
