package com.sixbean.testpike.common.storage;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Binds a multipart upload endpoint to its registered {@link UploadChannel}.
 * The endpoint census gate (tools/upload_channel_gate.py) requires this
 * annotation on every controller method that receives a MultipartFile; an
 * unbound endpoint fails the static suite.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Upload {

    /** Registered channel this endpoint belongs to. */
    UploadChannel value();
}
