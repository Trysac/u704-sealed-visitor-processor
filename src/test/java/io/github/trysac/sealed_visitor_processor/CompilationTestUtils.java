package io.github.trysac.sealed_visitor_processor;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Utility for compiling test sources with the annotation processor and loading generated classes.
 */
final class CompilationTestUtils {

  /** Creates a new instance; not used. */
  private CompilationTestUtils() {}

  static CompilationResult compile(List<SourceFile> sources, String... extraOptions)
      throws IOException {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8);

    Path tempDir = Files.createTempDirectory("sealed-visitor-test");
    Path sourceDir = tempDir.resolve("src");
    Path classDir = tempDir.resolve("classes");
    Path generatedDir = tempDir.resolve("generated");
    Files.createDirectories(sourceDir);
    Files.createDirectories(classDir);
    Files.createDirectories(generatedDir);

    // Write source files
    for (SourceFile source : sources) {
      Path sourcePath =
          sourceDir.resolve(source.packageName().replace('.', '/')).resolve(source.fileName());
      Files.createDirectories(sourcePath.getParent());
      Files.writeString(sourcePath, source.content());
    }

    List<String> options = new ArrayList<>();
    options.add("-classpath");
    options.add(System.getProperty("java.class.path"));
    options.add("-processorpath");
    options.add(System.getProperty("java.class.path"));
    options.add("-processor");
    options.add(SealedVisitorProcessor.class.getName());
    options.add("-d");
    options.add(classDir.toString());
    options.add("-s");
    options.add(generatedDir.toString());
    options.add("-Xlint:all");
    options.add("-Werror");
    options.addAll(Arrays.asList(extraOptions));

    Iterable<? extends JavaFileObject> compilationUnits =
        fileManager.getJavaFileObjectsFromFiles(listSourceFiles(sourceDir));
    JavaCompiler.CompilationTask task =
        compiler.getTask(null, fileManager, diagnostics, options, null, compilationUnits);
    boolean success = task.call();
    fileManager.close();

    List<Diagnostic<? extends JavaFileObject>> diagnosticList = diagnostics.getDiagnostics();
    return new CompilationResult(success, diagnosticList, classDir, generatedDir);
  }

  private static List<File> listSourceFiles(Path sourceDir) throws IOException {
    try (var stream = Files.walk(sourceDir)) {
      return stream
          .filter(Files::isRegularFile)
          .filter(path -> path.toString().endsWith(".java"))
          .map(Path::toFile)
          .toList();
    }
  }

  record CompilationResult(
      boolean success,
      List<Diagnostic<? extends JavaFileObject>> diagnostics,
      Path classDir,
      Path generatedDir) {

    ClassLoader classLoader() throws IOException {
      return new URLClassLoader(
          new URL[] {classDir.toUri().toURL()}, CompilationTestUtils.class.getClassLoader());
    }

    List<String> generatedSourceFiles() throws IOException {
      List<String> result = new ArrayList<>();
      try (var stream = Files.walk(generatedDir)) {
        stream
            .filter(Files::isRegularFile)
            .filter(path -> path.toString().endsWith(".java"))
            .sorted()
            .forEach(
                path -> {
                  try {
                    result.add(Files.readString(path));
                  } catch (IOException e) {
                    throw new RuntimeException(e);
                  }
                });
      }
      return result;
    }
  }

  record SourceFile(String packageName, String fileName, String content) {
    static SourceFile of(String packageName, String fileName, String content) {
      return new SourceFile(packageName, fileName, content);
    }
  }
}
