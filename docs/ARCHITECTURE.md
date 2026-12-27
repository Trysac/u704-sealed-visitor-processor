# Architecture

## Overview

`sealed-visitor-processor` is a compile-time annotation processor that generates exhaustive visitor interfaces and dispatch helpers for sealed hierarchies. It uses only the JDK's `javax.annotation.processing` API.

## Design Decisions

- **Single `@Visitable` annotation**: Marks the sealed root type. The processor expands nested sealed types to their concrete leaves.
- **Deterministic generation**: The order of visitor methods and `fold` parameters follows the order of the `permits` clause, recursively depth-first. Method names are derived from simple names, disambiguated with enclosing class names when collisions occur.
- **Exhaustiveness guaranteed by compiler**: Generated `accept` and `fold` use pattern matching switches on sealed types, so the compiler checks exhaustiveness. Adding a new permitted type will cause compilation errors in client code (including the generated visitor implementations).
- **No external dependencies**: Standard library only, maximizing compatibility.
- **Source retention**: The annotation is `SOURCE` retention; it does not appear in compiled bytecode.

## Generated Artifacts

For a sealed type `Shape`, the processor generates:

- `ShapeVisitor<R>` interface with one method per concrete leaf type.
- `Shapes` utility class with static `accept` and `fold` methods.
- If `defaultMethod = true`, also `ShapeDefaultVisitor<R>` abstract class.

## Error Handling

- Non-sealed types produce a compile error `@Visitable needs a sealed type`.
- Non-sealed permitted subtypes produce error `cannot visit non-sealed type '<name>'`.
- Duplicate method names (after disambiguation attempts) are reported as errors.

## Testing

Tests use the Java Compiler API (`javax.tools`) to compile source snippets with the processor and verify generated code behavior. They cover all acceptance criteria, including compilation failures and determinism.
