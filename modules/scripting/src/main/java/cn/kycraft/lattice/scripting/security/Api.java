package cn.kycraft.lattice.scripting.security;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Marks a method or type as part of the script-facing API. */
@Retention(RetentionPolicy.RUNTIME)
public @interface Api {
    /**
     * Whether the annotated member is exported to scripts.
     *
     * @return whether the member is exported
     */
    boolean export() default true;

    /** Describes one named security parameter. */
    public @interface Parameters {
        /**
         * Parameter name.
         *
         * @return parameter name
         */
        String name();

        /**
         * Parameter value used by the security policy.
         *
         * @return parameter value
         */
        String value() default "";
    }

    /**
     * Security parameters attached to the API member.
     *
     * @return declared security parameters
     */
    Parameters[] parameters() default {};

    /**
     * Security conditions that must allow access to the API member.
     *
     * @return required security condition types
     */
    Class<? extends SecurityCheckCondition>[] conditions() default {};
}
