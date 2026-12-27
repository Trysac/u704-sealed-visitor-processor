package io.github.trysac.sealed_visitor_processor;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a sealed type for generation of a visitor interface, a dispatch helper class, and
 * optionally a default visitor.
 *
 * <p>The annotated type must be sealed. The processor generates:
 *
 * <ul>
 *   <li>{@code <Type>Visitor<R>} with one method per concrete leaf type in the sealed hierarchy,
 *       expanding nested sealed types.
 *   <li>{@code <Type>s} with static {@code accept} and {@code fold} methods for exhaustiveness.
 *   <li>If {@code defaultMethod} is {@code true}, also {@code <Type>DefaultVisitor<R>} providing
 *       default implementations that delegate to a single {@code visitDefault} method.
 * </ul>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.SOURCE)
public @interface Visitable {
  /**
   * If {@code true}, generate a default visitor class in addition to the regular visitor interface.
   *
   * @return whether to generate the default visitor
   */
  boolean defaultMethod() default false;
}
