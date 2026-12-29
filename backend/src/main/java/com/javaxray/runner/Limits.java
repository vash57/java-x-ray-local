package com.javaxray.runner;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Limits applied to every traced program (xray.* in application.properties). */
@ConfigurationProperties("xray")
public record Limits(int maxSteps, long timeoutMs, int maxOutputChars, int maxSourceChars) {
}
