package com.twinchainstudios.ourkanban.api.core;

import java.util.Set;

/** Attached as Authentication details when a request is authenticated with an API key. */
public record ApiKeyPrincipal(Long keyId, Set<String> scopes, Set<Long> projectIds, Set<Long> workGroupIds) {}
