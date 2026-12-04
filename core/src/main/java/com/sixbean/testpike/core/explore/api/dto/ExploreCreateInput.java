package com.sixbean.testpike.core.explore.api.dto;


public record ExploreCreateInput(String goalText, String startUrl, Long envId, String credRef,
                                 String loginStateName,
                                 String requestMethod, String requestEnvelopeJson) {

    public ExploreCreateInput(String goalText, String startUrl, Long envId, String credRef,
                              String loginStateName) {
        this(goalText, startUrl, envId, credRef, loginStateName, null, null);
    }

    public ExploreCreateInput(String goalText, String startUrl, Long envId, String credRef) {
        this(goalText, startUrl, envId, credRef, null, null, null);
    }

 
    public ExploreCreateInput(String goalText, String startUrl, Long envId) {
        this(goalText, startUrl, envId, null, null);
    }

 
    public ExploreCreateInput(String goalText, String startUrl) {
        this(goalText, startUrl, null, null, null);
    }
}
