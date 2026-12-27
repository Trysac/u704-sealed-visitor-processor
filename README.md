# Sealed Visitor Processor

An annotation processor that generates exhaustive visitors and fold methods for sealed Java hierarchies at compile time.

## Installation

This library is not yet published to Maven Central. Install it from the repository by cloning and building:

```bash
git clone <repository-url>
cd sealed-visitor-processor
mvn install
```

Then add the dependency to your `pom.xml`:

```xml
<dependency>
  <groupId>io.github.trysac</groupId>
  <artifactId>sealed-visitor-processor</artifactId>
  <version>0.1.0</version>
</dependency>
```

JDK 23 and later do not run annotation processors found only on the class path, so declare the processor in the compiler plugin:

```xml
<plugin>
  <groupId>org.apache.maven.plugins</groupId>
  <artifactId>maven-compiler-plugin</artifactId>
  <version>3.13.0</version>
  <configuration>
    <annotationProcessorPaths>
      <path>
        <groupId>io.github.trysac</groupId>
        <artifactId>sealed-visitor-processor</artifactId>
        <version>0.1.0</version>
      </path>
    </annotationProcessorPaths>
  </configuration>
</plugin>
```

With plain `javac`, pass `-processorpath` with the library jar, or `-proc:full`.

## Usage

Annotate a sealed type with `@Visitable`. One type per file:

```java
// demo/Shape.java
package demo;

import io.github.trysac.sealed_visitor_processor.Visitable;

@Visitable
public sealed interface Shape permits Circle, Square {}
```

```java
// demo/Circle.java
package demo;

final class Circle implements Shape {}
```

```java
// demo/Square.java
package demo;

final class Square implements Shape {}
```

The default package works too: omit the `package` line and the import stays the same.

The processor generates:

- `ShapeVisitor<R>` interface with methods `visitCircle(Circle)` and `visitSquare(Square)`.
- `Shapes` class with static `accept` and `fold` methods.

Example usage:

```java
Shape shape = new Circle();
String result = Shapes.accept(shape, new ShapeVisitor<String>() {
    public String visitCircle(Circle c) { return "circle"; }
    public String visitSquare(Square s) { return "square"; }
});
// result == "circle"

int folded = Shapes.fold(shape, c -> 1, s -> 2);
// folded == 1
```

Set `defaultMethod = true` to also generate a `ShapeDefaultVisitor<R>` with a single `visitDefault(Shape)` method.

## How to verify

Run the included tests:

```bash
mvn test
```

All acceptance criteria from the specification are covered, including compilation failure tests using the Java Compiler API and byte-for-byte determinism checks.

## Conformance

The processor has been tested against the specification's acceptance items. It has not been run against any external conformance suite.
