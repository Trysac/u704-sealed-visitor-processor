package io.github.trysac.sealed_visitor_processor;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;

/**
 * Annotation processor that generates exhaustive visitor and fold implementations for sealed
 * hierarchies annotated with {@link Visitable}.
 *
 * <p>The processor validates that the annotated type is sealed and that all permitted subtypes are
 * either final classes or sealed types (which are recursively expanded). Non-sealed subtypes are
 * rejected. Generation is deterministic: the order of permitted subtypes follows the order in the
 * {@code permits} clause, and method names are derived from simple names (disambiguated with
 * enclosing class names when necessary).
 */
@SupportedAnnotationTypes("io.github.trysac.sealed_visitor_processor.Visitable")
public class SealedVisitorProcessor extends AbstractProcessor {

  /** Creates the processor. */
  public SealedVisitorProcessor() {}

  @Override
  public SourceVersion getSupportedSourceVersion() {
    return SourceVersion.latestSupported();
  }

  @Override
  @SuppressWarnings("DoNotClaimAnnotations")
  public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment roundEnv) {
    for (Element element : roundEnv.getElementsAnnotatedWith(Visitable.class)) {
      if (element instanceof TypeElement typeElement) {
        processType(typeElement);
      }
    }
    // Claiming @Visitable is intentional: javac's -Xlint:processing requires the annotation to be
    // claimed by a processor, and no other processor handles it.
    return true;
  }

  private void processType(TypeElement rootType) {
    if (!rootType.getModifiers().contains(Modifier.SEALED)) {
      error("@Visitable needs a sealed type", rootType);
      return;
    }

    try {
      Hierarchy hierarchy =
          Hierarchy.build(rootType, processingEnv.getTypeUtils(), processingEnv.getMessager());
      if (hierarchy.hasErrors()) {
        return;
      }
      generateVisitorInterface(rootType, hierarchy);
      generateHelperClass(rootType, hierarchy);
      Visitable annotation = rootType.getAnnotation(Visitable.class);
      if (annotation.defaultMethod()) {
        generateDefaultVisitor(rootType, hierarchy);
      }
    } catch (ProcessingException e) {
      error(e.getMessage(), e.getElement());
    }
  }

  private void error(String message, Element element) {
    processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
  }

  // ---------------------------------------------------------------------
  // Code generation
  // ---------------------------------------------------------------------

  private void generateVisitorInterface(TypeElement rootType, Hierarchy hierarchy)
      throws ProcessingException {
    String packageName =
        processingEnv.getElementUtils().getPackageOf(rootType).getQualifiedName().toString();
    String visitorName = rootType.getSimpleName() + "Visitor";
    String content =
        packageDeclaration(packageName)
            + "/**\n"
            + " * Visitor for {@link "
            + rootType.getQualifiedName()
            + "}.\n"
            + " */\n"
            + "public interface "
            + visitorName
            + "<R> {\n";
    for (LeafType leaf : hierarchy.leaves()) {
      content += "  R " + leaf.methodName() + "(" + leaf.qualifiedName() + " value);\n";
    }
    content += "}\n";
    writeSourceFile(packageName, visitorName, content);
  }

  private void generateHelperClass(TypeElement rootType, Hierarchy hierarchy)
      throws ProcessingException {
    String packageName =
        processingEnv.getElementUtils().getPackageOf(rootType).getQualifiedName().toString();
    String helperName = rootType.getSimpleName() + "s";
    String visitorName = rootType.getSimpleName() + "Visitor";
    String content =
        packageDeclaration(packageName)
            + "import java.util.function.Function;\n\n"
            + "/**\n"
            + " * Static dispatch helpers for {@link "
            + rootType.getQualifiedName()
            + "}.\n"
            + " */\n"
            + "public final class "
            + helperName
            + " {\n"
            + "  /** Utility class; not instantiable. */\n"
            + "  private "
            + helperName
            + "() {}\n\n"
            + generateAcceptMethod(rootType, hierarchy, visitorName)
            + "\n"
            + generateFoldMethod(rootType, hierarchy);
    // generate private fold/accept methods for nested sealed types
    for (SealedType sealed : hierarchy.sealedSubtypes()) {
      content += "\n" + generateAcceptMethod(sealed.typeElement(), hierarchy, visitorName, false);
      content += "\n" + generateFoldMethod(sealed.typeElement(), hierarchy, false);
    }
    content += "}\n";
    writeSourceFile(packageName, helperName, content);
  }

  private void generateDefaultVisitor(TypeElement rootType, Hierarchy hierarchy)
      throws ProcessingException {
    String packageName =
        processingEnv.getElementUtils().getPackageOf(rootType).getQualifiedName().toString();
    String defaultVisitorName = rootType.getSimpleName() + "DefaultVisitor";
    String visitorName = rootType.getSimpleName() + "Visitor";
    String content =
        packageDeclaration(packageName)
            + "/**\n"
            + " * Abstract default visitor for {@link "
            + rootType.getQualifiedName()
            + "}.\n"
            + " * Implement {@link #visitDefault("
            + rootType.getSimpleName()
            + ")}.\n"
            + " */\n"
            + "public abstract class "
            + defaultVisitorName
            + "<R> implements "
            + visitorName
            + "<R> {\n"
            + "  /** Creates a default visitor. */\n"
            + "  protected "
            + defaultVisitorName
            + "() {}\n\n"
            + "  public abstract R visitDefault("
            + rootType.getQualifiedName()
            + " value);\n\n";
    for (LeafType leaf : hierarchy.leaves()) {
      content +=
          "  @Override public R " + leaf.methodName() + "(" + leaf.qualifiedName() + " value) {\n";
      content += "    return visitDefault(value);\n";
      content += "  }\n\n";
    }
    content += "}\n";
    writeSourceFile(packageName, defaultVisitorName, content);
  }

  private String generateAcceptMethod(TypeElement type, Hierarchy hierarchy, String visitorName) {
    return generateAcceptMethod(type, hierarchy, visitorName, true);
  }

  private String generateAcceptMethod(
      TypeElement type, Hierarchy hierarchy, String visitorName, boolean isRoot) {
    String methodName = isRoot ? "accept" : "accept" + type.getSimpleName();
    String paramType = type.getQualifiedName().toString();
    String method =
        "  public static <R> R "
            + methodName
            + "("
            + paramType
            + " value, "
            + visitorName
            + "<R> visitor) {\n"
            + "    if (value == null) {\n"
            + "      throw new NullPointerException(\"value is null\");\n"
            + "    }\n"
            + "    return switch (value) {\n";
    for (Subtype subtype : hierarchy.directSubtypes(type)) {
      if (subtype instanceof LeafType leaf) {
        method +=
            "      case " + leaf.qualifiedName() + " v -> visitor." + leaf.methodName() + "(v);\n";
      } else if (subtype instanceof SealedType sealed) {
        String sealedMethodName = "accept" + sealed.typeElement().getSimpleName();
        method +=
            "      case "
                + sealed.typeElement().getQualifiedName()
                + " v -> "
                + sealedMethodName
                + "(v, visitor);\n";
      }
    }
    method += "    };\n";
    method += "  }\n";
    return method;
  }

  private String generateFoldMethod(TypeElement type, Hierarchy hierarchy) {
    return generateFoldMethod(type, hierarchy, true);
  }

  private String generateFoldMethod(TypeElement type, Hierarchy hierarchy, boolean isRoot) {
    String methodName = isRoot ? "fold" : "fold" + type.getSimpleName();
    String paramType = type.getQualifiedName().toString();
    List<LeafType> leaves = hierarchy.leavesOf(type);
    String method = "  public static <R> R " + methodName + "(" + paramType + " value";
    for (int i = 0; i < leaves.size(); i++) {
      method += ", Function<" + leaves.get(i).qualifiedName() + ", R> f" + i;
    }
    method +=
        ") {\n"
            + "    if (value == null) {\n"
            + "      throw new NullPointerException(\"value is null\");\n"
            + "    }\n"
            + "    return switch (value) {\n";
    int leafCounter = 0;
    for (Subtype subtype : hierarchy.directSubtypes(type)) {
      if (subtype instanceof LeafType leaf) {
        method += "      case " + leaf.qualifiedName() + " v -> f" + leafCounter + ".apply(v);\n";
        leafCounter++;
      } else if (subtype instanceof SealedType sealed) {
        int start = leafCounter;
        int count = hierarchy.leavesOf(sealed.typeElement()).size();
        StringBuilder args = new StringBuilder();
        for (int k = 0; k < count; k++) {
          if (k > 0) args.append(", ");
          args.append("f").append(start + k);
        }
        method +=
            "      case "
                + sealed.typeElement().getQualifiedName()
                + " v -> fold"
                + sealed.typeElement().getSimpleName()
                + "(v, "
                + args
                + ");\n";
        leafCounter += count;
      }
    }
    method += "    };\n";
    method += "  }\n";
    return method;
  }

  /** Returns the package line with its blank line, or nothing for the unnamed package. */
  private static String packageDeclaration(String packageName) {
    return packageName.isEmpty() ? "" : "package " + packageName + ";\n\n";
  }

  /** Returns the qualified name of a generated type; the unnamed package adds no prefix. */
  private static String qualifiedName(String packageName, String className) {
    return packageName.isEmpty() ? className : packageName + "." + className;
  }

  private void writeSourceFile(String packageName, String className, String content)
      throws ProcessingException {
    try {
      Writer writer =
          processingEnv
              .getFiler()
              .createSourceFile(qualifiedName(packageName, className))
              .openWriter();
      writer.write(content);
      writer.close();
    } catch (IOException e) {
      throw new ProcessingException("Could not write source file: " + e.getMessage(), null);
    }
  }

  // ---------------------------------------------------------------------
  // Data model
  // ---------------------------------------------------------------------

  private static class ProcessingException extends Exception {
    private static final long serialVersionUID = 1L;
    private final transient Element element;

    ProcessingException(String message, Element element) {
      super(message);
      this.element = element;
    }

    Element getElement() {
      return element;
    }
  }

  private abstract static class Subtype {}

  private static final class LeafType extends Subtype {
    private final String methodName;
    private final String qualifiedName;

    LeafType(TypeElement typeElement, String methodName) {
      this.methodName = methodName;
      this.qualifiedName = typeElement.getQualifiedName().toString();
    }

    String methodName() {
      return methodName;
    }

    String qualifiedName() {
      return qualifiedName;
    }
  }

  private static final class SealedType extends Subtype {
    private final TypeElement typeElement;
    private final List<Subtype> subtypes = new ArrayList<>();
    private final List<LeafType> leaves = new ArrayList<>();

    SealedType(TypeElement typeElement) {
      this.typeElement = typeElement;
    }

    TypeElement typeElement() {
      return typeElement;
    }

    List<Subtype> directSubtypes() {
      return subtypes;
    }

    List<LeafType> leaves() {
      return leaves;
    }
  }

  private static final class BuildState {
    boolean hasErrors;
  }

  private static final class Hierarchy {
    private final List<LeafType> allLeaves;
    private final List<SealedType> allSealed;
    private final boolean hasErrors;

    Hierarchy(List<LeafType> allLeaves, List<SealedType> allSealed, boolean hasErrors) {
      this.allLeaves = allLeaves;
      this.allSealed = allSealed;
      this.hasErrors = hasErrors;
    }

    static Hierarchy build(
        TypeElement rootType, Types types, javax.annotation.processing.Messager messager)
        throws ProcessingException {
      BuildState state = new BuildState();
      if (!rootType.getModifiers().contains(Modifier.SEALED)) {
        messager.printMessage(Diagnostic.Kind.ERROR, "@Visitable needs a sealed type", rootType);
        return new Hierarchy(List.of(), List.of(), true);
      }
      List<SealedType> sealed = new ArrayList<>();
      SealedType root = buildNode(rootType, types, messager, sealed, state);
      return new Hierarchy(root.leaves(), sealed, state.hasErrors);
    }

    private static SealedType buildNode(
        TypeElement type,
        Types types,
        javax.annotation.processing.Messager messager,
        List<SealedType> allSealed,
        BuildState state)
        throws ProcessingException {
      SealedType node = new SealedType(type);
      allSealed.add(node);
      List<? extends TypeMirror> permitted = type.getPermittedSubclasses();
      // Need to collect method names to detect collisions
      Set<String> methodNames = new HashSet<>();
      List<TypeElement> permittedElements = new ArrayList<>();
      for (TypeMirror mirror : permitted) {
        TypeElement permittedType = (TypeElement) types.asElement(mirror);
        if (permittedType == null) {
          messager.printMessage(Diagnostic.Kind.ERROR, "Cannot resolve permitted subtype", type);
          state.hasErrors = true;
          node.subtypes.clear();
          return node;
        }
        permittedElements.add(permittedType);
      }
      // First pass: check for non-sealed and build method names
      for (TypeElement permittedType : permittedElements) {
        if (permittedType.getModifiers().contains(Modifier.NON_SEALED)) {
          messager.printMessage(
              Diagnostic.Kind.ERROR,
              "cannot visit non-sealed type '" + permittedType.getSimpleName() + "'",
              permittedType);
          state.hasErrors = true;
          node.subtypes.clear();
          return node;
        }
        if (permittedType.getModifiers().contains(Modifier.SEALED)) {
          // It's sealed, recursively process
          SealedType child = buildNode(permittedType, types, messager, allSealed, state);
          node.subtypes.add(child);
          for (LeafType leaf : child.leaves()) {
            checkAndAddLeaf(leaf, node, methodNames, messager, permittedType, state);
          }
        } else if (permittedType.getKind() == ElementKind.RECORD
            || permittedType.getKind() == ElementKind.ENUM
            || permittedType.getModifiers().contains(Modifier.FINAL)) {
          // It's a leaf
          String methodName = generateMethodName(permittedType);
          LeafType leaf = new LeafType(permittedType, methodName);
          node.subtypes.add(leaf);
          checkAndAddLeaf(leaf, node, methodNames, messager, permittedType, state);
        } else {
          // Not final, not sealed, not non-sealed? Should not happen for valid sealed types.
          messager.printMessage(
              Diagnostic.Kind.ERROR,
              "permitted subtype must be final, sealed, or non-sealed",
              permittedType);
          state.hasErrors = true;
          node.subtypes.clear();
          return node;
        }
      }
      // Now collect leaves in order for this node
      for (Subtype subtype : node.subtypes) {
        if (subtype instanceof LeafType leaf) {
          node.leaves.add(leaf);
        } else if (subtype instanceof SealedType sealed) {
          node.leaves.addAll(sealed.leaves());
        }
      }
      return node;
    }

    private static void checkAndAddLeaf(
        LeafType leaf,
        SealedType node,
        Set<String> methodNames,
        javax.annotation.processing.Messager messager,
        TypeElement permittedType,
        BuildState state) {
      if (methodNames.contains(leaf.methodName())) {
        messager.printMessage(
            Diagnostic.Kind.ERROR,
            "duplicate method name '"
                + leaf.methodName()
                + "' for leaf types in "
                + node.typeElement().getQualifiedName(),
            permittedType);
        state.hasErrors = true;
      } else {
        methodNames.add(leaf.methodName());
      }
    }

    private static String generateMethodName(TypeElement leafType) {
      String simpleName = leafType.getSimpleName().toString();
      List<String> enclosingNames = new ArrayList<>();
      Element current = leafType.getEnclosingElement();
      while (current != null && current.getKind() != ElementKind.PACKAGE) {
        enclosingNames.add(0, current.getSimpleName().toString());
        current = current.getEnclosingElement();
      }
      StringBuilder methodName = new StringBuilder("visit");
      for (String name : enclosingNames) {
        methodName.append(name);
      }
      methodName.append(simpleName);
      return methodName.toString();
    }

    boolean hasErrors() {
      return hasErrors;
    }

    List<LeafType> leaves() {
      return allLeaves;
    }

    List<SealedType> sealedSubtypes() {
      // exclude root
      List<SealedType> result = new ArrayList<>(allSealed);
      result.remove(0); // root is first
      return result;
    }

    List<Subtype> directSubtypes(TypeElement type) {
      for (SealedType sealed : allSealed) {
        if (sealed.typeElement().equals(type)) {
          return sealed.directSubtypes();
        }
      }
      throw new IllegalArgumentException("Type not found: " + type);
    }

    List<LeafType> leavesOf(TypeElement type) {
      for (SealedType sealed : allSealed) {
        if (sealed.typeElement().equals(type)) {
          return sealed.leaves();
        }
      }
      throw new IllegalArgumentException("Type not found: " + type);
    }
  }
}
