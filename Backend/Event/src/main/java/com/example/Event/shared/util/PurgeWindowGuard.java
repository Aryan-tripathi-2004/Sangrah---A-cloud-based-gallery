package com.example.Event.shared.util;

import com.example.Event.shared.exception.PurgeWindowActiveException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

@Component
public class PurgeWindowGuard {

    public static final LocalTime NIGHTLY_PURGE_START = LocalTime.of(23, 55);

    private final ZoneId appZone;
    private final Clock clock;

    @Autowired
    public PurgeWindowGuard(@Value("${app.timezone:Asia/Kolkata}") String timezone) {
        this(ZoneId.of(timezone), Clock.system(ZoneId.of(timezone)));
    }

    public PurgeWindowGuard(ZoneId appZone, Clock clock) {
        this.appZone = appZone;
        this.clock = clock;
    }

    public ZoneId getAppZone() {
        return appZone;
    }

    public Instant now() {
        return Instant.now(clock);
    }

    public boolean isInNightlyPurgeWindow() {
        return !LocalTime.now(clock.withZone(appZone)).isBefore(NIGHTLY_PURGE_START);
    }

    public Instant nextMidnightResumption() {
        return LocalDate.now(clock.withZone(appZone)).plusDays(1).atStartOfDay(appZone).toInstant();
    }

    public Instant currentDayPurgeDeadline() {
        return ZonedDateTime.of(LocalDate.now(clock.withZone(appZone)), NIGHTLY_PURGE_START, appZone).toInstant();
    }

    public void assertNotInNightlyPurgeWindow(String operationName) {
        if (isInNightlyPurgeWindow()) {
            throw new PurgeWindowActiveException(
                    "Nightly cleanup runs 11:55 PM - 12:00 AM IST. " + operationName
                            + " resumes at 12:00 AM IST, or use Permanent Delete to purge immediately.",
                    nextMidnightResumption());
        }
    }
}
