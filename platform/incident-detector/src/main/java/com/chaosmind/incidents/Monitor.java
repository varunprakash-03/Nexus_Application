package com.chaosmind.incidents;

import java.time.Instant;
import java.util.UUID;

final class Monitor {
    enum State { UNKNOWN, HEALTHY, DEGRADED, UNAVAILABLE, RECOVERING }
    enum Signal { OK, HTTP_ERROR, UNREACHABLE, DOWN, INVALID }
    record Incident(UUID id, String target, Instant firstFailure, Instant detected,
                    Signal trigger, Instant resolved) {}
    record Status(String target, State state, Instant checkedAt, Signal signal,
                  int failures, int recoveryChecks, Incident active) {}

    private final String target;
    private Instant firstFailure;
    private Status current;

    Monitor(String target) {
        this.target = target;
        current = new Status(target, State.UNKNOWN, null, null, 0, 0, null);
    }

    synchronized Status status() {
        return current;
    }

    // Emit exactly one event on opening and one on confirmed recovery.
    synchronized Incident observe(Signal signal, Instant now) {
        Incident active = current.active();
        Incident event = null;
        int failures = 0;
        int recovery = 0;
        State state;
        if (signal == Signal.INVALID) {
            // Missing probe routes or malformed responses do not establish an outage.
            state = active == null ? State.UNKNOWN : State.UNAVAILABLE;
        } else if (signal == Signal.OK) {
            state = State.HEALTHY;
            if (active != null) {
                recovery = current.recoveryChecks() + 1;
                state = State.RECOVERING;
                if (recovery >= 3) {
                    event = new Incident(active.id(), target, active.firstFailure(), active.detected(),
                            active.trigger(), now);
                    active = null;
                    state = State.HEALTHY;
                    recovery = 0;
                }
            }
        } else {
            failures = current.failures() + 1;
            if (failures == 1) firstFailure = now;
            if (active == null && failures >= 3) {
                event = new Incident(UUID.randomUUID(), target, firstFailure, now, signal, null);
                active = event;
            }
            state = active == null ? State.DEGRADED : State.UNAVAILABLE;
        }
        current = new Status(target, state, now, signal, failures, recovery, active);
        return event;
    }
}
