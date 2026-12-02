package com.tidewise.common;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The spare Android phone that texts for SMS_MODE=android (prefix "tidewise.android-sms").
 * Set only in the local start script, outside the repo.
 *
 * @param url      ANDROID_SMS_URL: the app's send address, e.g. http://192.168.43.1:8080/message
 * @param username ANDROID_SMS_USER: shown in the app's Local Server section
 * @param password ANDROID_SMS_PASSWORD: shown there too
 */
@ConfigurationProperties(prefix = "tidewise.android-sms")
public record AndroidSmsProperties(
        @DefaultValue("") String url,
        @DefaultValue("") String username,
        @DefaultValue("") String password
) {
    public boolean configured() {
        return !url.isBlank() && !username.isBlank() && !password.isBlank();
    }

    /** Never print the password. */
    @Override
    public String toString() {
        return "AndroidSmsProperties[url=" + url + ", username=" + (username.isBlank() ? "" : "set")
                + ", password=" + (password.isBlank() ? "" : "***") + "]";
    }
}
