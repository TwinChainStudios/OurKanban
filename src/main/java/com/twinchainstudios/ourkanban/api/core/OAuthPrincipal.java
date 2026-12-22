package com.twinchainstudios.ourkanban.api.core;

import java.util.Set;

/** Attached as Authentication details when a request is authenticated with an OAuth access token. */
public record OAuthPrincipal(Long grantId, String appName, Set<String> scopes) {}
