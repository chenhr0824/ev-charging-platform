package com.evcharging.assets.security;

import jakarta.servlet.http.HttpServletRequest;

/** Integration seam for D's IdentityFacade. Identity must come from the server session. */
public interface AssetIdentityProvider {
    AssetActor currentActor(HttpServletRequest request);
}
