package io.github.trysac.sealed_visitor_processor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Acceptance tests for the {@code @Visitable} annotation processor. */
class VisitorGenerationTest {

  /** Creates the test instance. */
  VisitorGenerationTest() {}

  private static final String IMPORT_VISITABLE =
      "import io.github.trysac.sealed_visitor_processor.Visitable;";

  private static CompilationTestUtils.SourceFile src(String name, String... lines) {
    return CompilationTestUtils.SourceFile.of(
        "test", name + ".java", "package test;\n" + String.join("\n", lines) + "\n");
  }

  private static CompilationTestUtils.SourceFile shapeWithCircleAndSquare() {
    return src(
        "Shape",
        IMPORT_VISITABLE,
        "@Visitable",
        "public sealed interface Shape permits Circle, Square {}");
  }

  private static CompilationTestUtils.SourceFile circle() {
    return src("Circle", "final class Circle implements Shape {}");
  }

  private static CompilationTestUtils.SourceFile square() {
    return src("Square", "final class Square implements Shape {}");
  }

  @Test
  void generatesVisitorForShape() throws Exception {
    var result =
        CompilationTestUtils.compile(List.of(shapeWithCircleAndSquare(), circle(), square()));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    var classLoader = result.classLoader();
    Class<?> visitorClass = classLoader.loadClass("test.ShapeVisitor");
    assertNotNull(visitorClass);
    Method visitCircle =
        visitorClass.getMethod("visitCircle", classLoader.loadClass("test.Circle"));
    Method visitSquare =
        visitorClass.getMethod("visitSquare", classLoader.loadClass("test.Square"));
    assertNotNull(visitCircle);
    assertNotNull(visitSquare);
  }

  @Test
  void acceptDispatchesToRealType() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(
                shapeWithCircleAndSquare(),
                circle(),
                square(),
                src(
                    "Test",
                    "import java.util.function.Function;",
                    "class Test {",
                    "  static String accept(Shape shape) {",
                    "    return Shapes.accept(shape, new ShapeVisitor<String>() {",
                    "      public String visitCircle(Circle c) { return \"circle\"; }",
                    "      public String visitSquare(Square s) { return \"square\"; }",
                    "    });",
                    "  }",
                    "}")));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    var classLoader = result.classLoader();
    Class<?> testClass = classLoader.loadClass("test.Test");
    Method accept = testClass.getDeclaredMethod("accept", classLoader.loadClass("test.Shape"));
    accept.setAccessible(true);
    var circleCtor = classLoader.loadClass("test.Circle").getDeclaredConstructor();
    circleCtor.setAccessible(true);
    Object circle = circleCtor.newInstance();
    var squareCtor = classLoader.loadClass("test.Square").getDeclaredConstructor();
    squareCtor.setAccessible(true);
    Object square = squareCtor.newInstance();
    assertEquals("circle", accept.invoke(null, circle));
    assertEquals("square", accept.invoke(null, square));
  }

  @Test
  @DisplayName("the visitor calls the method of the real type")
  void visitorCallsTheMethodOfTheRealType() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(
                src(
                    "Shape",
                    IMPORT_VISITABLE,
                    "@Visitable sealed interface Shape permits Circle, Square {}"),
                circle(),
                square(),
                src(
                    "Test",
                    "class Test {",
                    "  static String accept(Shape shape) {",
                    "    return Shapes.accept(shape, new ShapeVisitor<String>() {",
                    "      public String visitCircle(Circle c) { return \"circle\"; }",
                    "      public String visitSquare(Square s) { return \"square\"; }",
                    "    });",
                    "  }",
                    "}")));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    String generated = String.join("\n", result.generatedSourceFiles());
    assertTrue(generated.contains("ShapeVisitor<R>"), generated);
    var classLoader = result.classLoader();
    Class<?> testClass = classLoader.loadClass("test.Test");
    Method accept = testClass.getDeclaredMethod("accept", classLoader.loadClass("test.Shape"));
    accept.setAccessible(true);
    var circleCtor = classLoader.loadClass("test.Circle").getDeclaredConstructor();
    circleCtor.setAccessible(true);
    Object circle = circleCtor.newInstance();
    var squareCtor = classLoader.loadClass("test.Square").getDeclaredConstructor();
    squareCtor.setAccessible(true);
    Object square = squareCtor.newInstance();
    assertEquals("circle", accept.invoke(null, circle));
    assertEquals("square", accept.invoke(null, square));
  }

  @Test
  void foldReturnsCorrectResults() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(
                shapeWithCircleAndSquare(),
                circle(),
                square(),
                src(
                    "Test",
                    "class Test {",
                    "  static int fold(Shape shape) {",
                    "    return Shapes.fold(shape, c -> 1, s -> 2);",
                    "  }",
                    "}")));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    var classLoader = result.classLoader();
    Class<?> testClass = classLoader.loadClass("test.Test");
    Method fold = testClass.getDeclaredMethod("fold", classLoader.loadClass("test.Shape"));
    fold.setAccessible(true);
    var circleCtor = classLoader.loadClass("test.Circle").getDeclaredConstructor();
    circleCtor.setAccessible(true);
    Object circle = circleCtor.newInstance();
    var squareCtor = classLoader.loadClass("test.Square").getDeclaredConstructor();
    squareCtor.setAccessible(true);
    Object square = squareCtor.newInstance();
    assertEquals(1, fold.invoke(null, circle));
    assertEquals(2, fold.invoke(null, square));
  }

  @Test
  void expandsNestedSealedType() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(
                src(
                    "Shape",
                    IMPORT_VISITABLE,
                    "@Visitable",
                    "public sealed interface Shape permits Circle, Polygon {}"),
                src("Circle", "final class Circle implements Shape {}"),
                src("Polygon", "sealed interface Polygon extends Shape permits Square, Hexagon {}"),
                src("Square", "final class Square implements Polygon {}"),
                src("Hexagon", "final class Hexagon implements Polygon {}")));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    var classLoader = result.classLoader();
    Class<?> visitorClass = classLoader.loadClass("test.ShapeVisitor");
    assertNotNull(visitorClass);
    // Should have visitCircle, visitSquare, visitHexagon; no visitPolygon
    assertNotNull(visitorClass.getMethod("visitCircle", classLoader.loadClass("test.Circle")));
    assertNotNull(visitorClass.getMethod("visitSquare", classLoader.loadClass("test.Square")));
    assertNotNull(visitorClass.getMethod("visitHexagon", classLoader.loadClass("test.Hexagon")));
    assertThrows(
        NoSuchMethodException.class,
        () -> visitorClass.getMethod("visitPolygon", classLoader.loadClass("test.Polygon")));
    // Visitor methods and fold parameters follow the permits order.
    String visitorSource =
        result.generatedSourceFiles().stream()
            .filter(s -> s.contains("interface ShapeVisitor"))
            .findFirst()
            .orElseThrow();
    int circleIndex = visitorSource.indexOf("visitCircle(");
    int squareIndex = visitorSource.indexOf("visitSquare(");
    int hexagonIndex = visitorSource.indexOf("visitHexagon(");
    assertTrue(
        circleIndex >= 0 && circleIndex < squareIndex && squareIndex < hexagonIndex, visitorSource);
    String shapesSource =
        result.generatedSourceFiles().stream()
            .filter(s -> s.contains("class Shapes"))
            .findFirst()
            .orElseThrow();
    int f0 = shapesSource.indexOf("Function<test.Circle, R> f0");
    int f1 = shapesSource.indexOf("Function<test.Square, R> f1");
    int f2 = shapesSource.indexOf("Function<test.Hexagon, R> f2");
    assertTrue(f0 >= 0 && f0 < f1 && f1 < f2, shapesSource);
  }

  @Test
  void supportsRecordLeaves() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(
                src(
                    "Shape",
                    IMPORT_VISITABLE,
                    "@Visitable",
                    "public sealed interface Shape permits Circle, Square {}"),
                src("Circle", "record Circle(int r) implements Shape {}"),
                src("Square", "record Square(int s) implements Shape {}"),
                src(
                    "Test",
                    "class Test {",
                    "  static String accept(Shape shape) {",
                    "    return Shapes.accept(shape, new ShapeVisitor<String>() {",
                    "      public String visitCircle(Circle c) { return \"circle\" + c.r(); }",
                    "      public String visitSquare(Square s) { return \"square\" + s.s(); }",
                    "    });",
                    "  }",
                    "}")));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    var classLoader = result.classLoader();
    Class<?> visitorClass = classLoader.loadClass("test.ShapeVisitor");
    assertNotNull(visitorClass.getMethod("visitCircle", classLoader.loadClass("test.Circle")));
    assertNotNull(visitorClass.getMethod("visitSquare", classLoader.loadClass("test.Square")));
    Class<?> testClass = classLoader.loadClass("test.Test");
    Method accept = testClass.getDeclaredMethod("accept", classLoader.loadClass("test.Shape"));
    accept.setAccessible(true);
    var circleCtor = classLoader.loadClass("test.Circle").getDeclaredConstructor(int.class);
    circleCtor.setAccessible(true);
    Object circle = circleCtor.newInstance(1);
    var squareCtor = classLoader.loadClass("test.Square").getDeclaredConstructor(int.class);
    squareCtor.setAccessible(true);
    Object square = squareCtor.newInstance(2);
    assertEquals("circle1", accept.invoke(null, circle));
    assertEquals("square2", accept.invoke(null, square));
  }

  @Test
  void expandsPolygonHierarchy() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(
                src(
                    "Polygon",
                    IMPORT_VISITABLE,
                    "@Visitable",
                    "public sealed interface Polygon permits Square, Hexagon {}"),
                src("Square", "final class Square implements Polygon {}"),
                src("Hexagon", "final class Hexagon implements Polygon {}")));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    var classLoader = result.classLoader();
    Class<?> visitorClass = classLoader.loadClass("test.PolygonVisitor");
    assertNotNull(visitorClass.getMethod("visitSquare", classLoader.loadClass("test.Square")));
    assertNotNull(visitorClass.getMethod("visitHexagon", classLoader.loadClass("test.Hexagon")));
    assertThrows(
        NoSuchMethodException.class,
        () -> visitorClass.getMethod("visitPolygon", classLoader.loadClass("test.Polygon")));
  }

  @Test
  void addingPermittedTypeBreaksVisitorCompilation() throws Exception {
    // Compile a valid hierarchy first, then compile again with an added type, expecting failure.
    var result1 =
        CompilationTestUtils.compile(List.of(shapeWithCircleAndSquare(), circle(), square()));
    assertTrue(result1.success());

    // Now add Triangle
    var result2 =
        CompilationTestUtils.compile(
            List.of(
                src(
                    "Shape",
                    IMPORT_VISITABLE,
                    "@Visitable",
                    "public sealed interface Shape permits Circle, Square, Triangle {}"),
                circle(),
                square(),
                src("Triangle", "final class Triangle implements Shape {}"),
                src(
                    "VisitorImpl",
                    "class VisitorImpl implements ShapeVisitor<String> {",
                    "  public String visitCircle(Circle c) { return \"circle\"; }",
                    "  public String visitSquare(Square s) { return \"square\"; }",
                    "}")));
    assertFalse(result2.success());
    boolean hasVisitTriangleError =
        result2.diagnostics().stream()
            .anyMatch(
                d ->
                    d.getKind() == Diagnostic.Kind.ERROR
                        && d.getMessage(Locale.ROOT).contains("visitTriangle"));
    assertTrue(hasVisitTriangleError, () -> diagnosticsToString(result2.diagnostics()));
  }

  @Test
  void defaultMethodGeneratesDefaultVisitor() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(
                src(
                    "Shape",
                    IMPORT_VISITABLE,
                    "@Visitable(defaultMethod = true)",
                    "public sealed interface Shape permits Circle, Square {}"),
                circle(),
                square()));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    String generated = String.join("\n", result.generatedSourceFiles());
    assertTrue(generated.contains("ShapeDefaultVisitor<R>"), generated);
    var classLoader = result.classLoader();
    Class<?> defaultVisitorClass = classLoader.loadClass("test.ShapeDefaultVisitor");
    assertNotNull(defaultVisitorClass);
    // It should have visitDefault method
    Method visitDefault =
        defaultVisitorClass.getMethod("visitDefault", classLoader.loadClass("test.Shape"));
    assertNotNull(visitDefault);
  }

  @Test
  void nonSealedTypeGivesCompileError() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(src("NotSealed", IMPORT_VISITABLE, "@Visitable", "public class NotSealed {}")));
    assertFalse(result.success());
    assertTrue(
        result.diagnostics().stream()
            .anyMatch(
                d ->
                    d.getKind() == Diagnostic.Kind.ERROR
                        && d.getMessage(Locale.ROOT).contains("@Visitable needs a sealed type")));
  }

  @Test
  void nonSealedSubtypeGivesCompileError() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(
                src(
                    "Shape",
                    IMPORT_VISITABLE,
                    "@Visitable",
                    "public sealed interface Shape permits Open {}"),
                src("Open", "non-sealed class Open implements Shape {}")));
    assertFalse(result.success());
    assertTrue(
        result.diagnostics().stream()
            .anyMatch(
                d ->
                    d.getKind() == Diagnostic.Kind.ERROR
                        && d.getMessage(Locale.ROOT)
                            .contains("cannot visit non-sealed type 'Open'")));
  }

  @Test
  void duplicateSimpleNameGetsQualifiedMethodNames() throws Exception {
    var result =
        CompilationTestUtils.compile(
            List.of(
                src(
                    "Shape",
                    IMPORT_VISITABLE,
                    "@Visitable",
                    "public sealed interface Shape permits A.Item, B.Item {}"),
                src("A", "class A {", "  static final class Item implements Shape {}", "}"),
                src("B", "class B {", "  static final class Item implements Shape {}", "}")));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    var classLoader = result.classLoader();
    Class<?> visitorClass = classLoader.loadClass("test.ShapeVisitor");
    assertNotNull(visitorClass.getMethod("visitAItem", classLoader.loadClass("test.A$Item")));
    assertNotNull(visitorClass.getMethod("visitBItem", classLoader.loadClass("test.B$Item")));
  }

  @Test
  void acceptNullThrowsNpeWithMessage() throws Exception {
    var result =
        CompilationTestUtils.compile(List.of(shapeWithCircleAndSquare(), circle(), square()));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    var classLoader = result.classLoader();
    Class<?> shapesClass = classLoader.loadClass("test.Shapes");
    Method accept =
        shapesClass.getMethod(
            "accept",
            classLoader.loadClass("test.Shape"),
            classLoader.loadClass("test.ShapeVisitor"));
    assertThrows(InvocationTargetException.class, () -> accept.invoke(null, null, null));
    // Check cause message
    try {
      accept.invoke(null, null, null);
    } catch (InvocationTargetException e) {
      Throwable cause = e.getCause();
      assertTrue(cause instanceof NullPointerException);
      assertEquals("value is null", cause.getMessage());
    }
  }

  @Test
  void generatedSourceIsDeterministic() throws Exception {
    List<CompilationTestUtils.SourceFile> sources =
        List.of(shapeWithCircleAndSquare(), circle(), square());
    var result1 = CompilationTestUtils.compile(sources);
    var result2 = CompilationTestUtils.compile(sources);
    assertTrue(result1.success(), () -> diagnosticsToString(result1.diagnostics()));
    assertTrue(result2.success(), () -> diagnosticsToString(result2.diagnostics()));
    List<String> files1 = result1.generatedSourceFiles();
    List<String> files2 = result2.generatedSourceFiles();
    assertEquals(files1.size(), files2.size());
    for (int i = 0; i < files1.size(); i++) {
      assertEquals(files1.get(i), files2.get(i), "Generated source should be byte-for-byte equal");
    }
  }

  @Test
  @DisplayName("generated source compiles with -Xlint:all -Werror")
  void compilesWithAllLintsAsErrors() throws Exception {
    var result =
        CompilationTestUtils.compile(List.of(shapeWithCircleAndSquare(), circle(), square()));
    assertTrue(
        result.success(),
        () ->
            "compilation with -Xlint:all -Werror failed: "
                + diagnosticsToString(result.diagnostics()));
  }

  @Test
  @DisplayName("a sealed type in the default package generates unqualified sources")
  void generatesVisitorInDefaultPackage() throws Exception {
    var shape =
        CompilationTestUtils.SourceFile.of(
            "",
            "Shape.java",
            IMPORT_VISITABLE
                + "\n@Visitable\npublic sealed interface Shape permits Circle, Square {}\n");
    var circle =
        CompilationTestUtils.SourceFile.of(
            "", "Circle.java", "final class Circle implements Shape {}\n");
    var square =
        CompilationTestUtils.SourceFile.of(
            "", "Square.java", "final class Square implements Shape {}\n");
    var result = CompilationTestUtils.compile(List.of(shape, circle, square));
    assertTrue(result.success(), () -> diagnosticsToString(result.diagnostics()));
    var classLoader = result.classLoader();
    Class<?> visitorClass = classLoader.loadClass("ShapeVisitor");
    assertNotNull(visitorClass.getMethod("visitCircle", classLoader.loadClass("Circle")));
    assertTrue(
        result.generatedSourceFiles().stream()
            .noneMatch(content -> content.startsWith("package ;")),
        "no generated file may declare an empty package");
  }

  private static String diagnosticsToString(
      List<Diagnostic<? extends javax.tools.JavaFileObject>> diagnostics) {
    StringBuilder sb = new StringBuilder();
    for (Diagnostic<? extends javax.tools.JavaFileObject> d : diagnostics) {
      sb.append(d.getKind()).append(": ").append(d.getMessage(Locale.ROOT)).append('\n');
    }
    return sb.toString();
  }
}
