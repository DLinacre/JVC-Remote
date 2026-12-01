package com.umote.remote.ir;

/**
 * Outcome of an IR transmission attempt.
 *
 * IMPORTANT: {@link #OK} only means that Android accepted the transmission
 * request. Android provides no feedback about whether a television received
 * or executed the command. Everything else means the command was NOT sent.
 */
public enum IrResult {
    /** The system accepted the IR transmission (TV response is unverified). */
    OK,
    /** android.hardware.consumerir is not declared/supported on this device. */
    IR_FEATURE_NOT_DECLARED,
    /** The CONSUMER_IR_SERVICE could not be obtained. */
    IR_SERVICE_UNAVAILABLE,
    /** The service exists but reports no IR emitter. */
    NO_IR_EMITTER,
    /** The requested carrier frequency is not within the device's supported ranges. */
    FREQUENCY_UNSUPPORTED,
    /** The transmission pattern failed validation. */
    INVALID_PATTERN,
    /** The system threw while transmitting. */
    TRANSMIT_REJECTED
}
