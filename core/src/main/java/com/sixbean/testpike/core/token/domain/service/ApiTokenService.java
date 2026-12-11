package com.sixbean.testpike.core.token.domain.service;

import com.sixbean.testpike.core.token.api.dto.ApiTokenCreateInput;
import com.sixbean.testpike.core.token.api.dto.ApiTokenCreated;
import com.sixbean.testpike.core.token.api.dto.ApiTokenUpdateInput;
import com.sixbean.testpike.core.token.api.dto.ApiTokenVerifyResult;
import com.sixbean.testpike.core.token.api.dto.ApiTokenView;

import java.util.List;


public interface ApiTokenService {

    
    ApiTokenCreated create(Long userId, ApiTokenCreateInput input);

 
    List<ApiTokenView> listByUser(Long userId);

    /**
     * Single-token read face for the detail drawer (owner ∪ ADMIN, decided
     * once here); the stored hash and the plaintext never leave core.
     */
    ApiTokenView detail(long id, Long operatorId);

    /**
     * Second edit of the display face (name / scopes / expiry / project pin).
     * The secret is untouched; the change is audited with action=update.
     */
    ApiTokenView update(long id, Long operatorId, ApiTokenUpdateInput input);

    /**
     * Mints a fresh one-time plaintext for the same token identity; the old
     * secret stops authenticating immediately. Audited with action=rotate.
     */
    ApiTokenCreated rotate(long id, Long operatorId);

    
    void revoke(Long id, Long operatorId);

    
    ApiTokenVerifyResult verify(String plaintext);
}
