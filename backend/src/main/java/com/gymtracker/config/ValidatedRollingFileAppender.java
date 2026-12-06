package com.gymtracker.config;

import ch.qos.logback.core.rolling.RollingFileAppender;

/**
 * Fail-closed {@link RollingFileAppender} for {@code private-prod} that refuses to start
 * or create any directories/files if {@code LOG_DIR} is missing, undefined, relative, UNC,
 * or fails {@link PrivateProdLoggingEnvironmentPostProcessor#validateLogDirectory(String)}.
 */
public class ValidatedRollingFileAppender<E> extends RollingFileAppender<E> {

    private String logDir;

    public String getLogDir() {
        return logDir;
    }

    public void setLogDir(String logDir) {
        this.logDir = logDir;
    }

    @Override
    public void start() {
        if (logDir == null || logDir.isBlank() || logDir.contains("_IS_UNDEFINED")) {
            addError("Refusing to start file appender without a validated absolute GYM_LOG_DIR.");
            return;
        }
        try {
            PrivateProdLoggingEnvironmentPostProcessor.validateLogDirectory(logDir);
        } catch (IllegalStateException ex) {
            addError("Refusing to start file appender: invalid GYM_LOG_DIR.");
            return;
        }
        super.start();
    }
}
