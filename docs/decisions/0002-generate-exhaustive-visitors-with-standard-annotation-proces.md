# Generate exhaustive visitors with standard annotation processing

Status: accepted (generated, pending human review)

## Context

Sealed hierarchies handled in many places require a separate switch in each location. Adding a new subtype becomes a compile-time error only if all switches are exhaustive; otherwise it silently falls through. The spec demands a compile-time generator that produces visitor interfaces and fold methods, making new subtypes break client code that does not handle them.

## Decision

Implement a single annotation processor (`SealedVisitorProcessor`) triggered by `@Visitable`. It traverses the sealed hierarchy, expands nested sealed types, and generates a visitor interface, a dispatch helper with `accept` and `fold`, and optionally a default visitor. The processor uses only the standard `javax.annotation.processing` API and is registered via `META-INF/services`.

## Consequences

Positive: Client code becomes exhaustive by construction; adding a type forces updates via compiler errors. Negative: Processor is limited to sealed hierarchies and rejects non-sealed types, which may be too restrictive for some designs. Generated code is deterministic, ensuring reproducible builds.
