package com.twinchainstudios.ourkanban.api.core;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Scope an API key must hold to call the endpoint. "public" needs no authentication,
 * "any" accepts any authenticated token, "read" accepts any read scope.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequireScope {
    String value();
}
