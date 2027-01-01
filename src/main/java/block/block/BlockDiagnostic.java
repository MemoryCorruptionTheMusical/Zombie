package block.block;

import java.time.Instant;

public record BlockDiagnostic(
        Instant timestamp,
        BlockPhase phase,
        String message,
        Throwable cause,
        long elapsedNanos) {

    public BlockDiagnostic(
            BlockPhase phase,
            String message) {

        this(
                Instant.now(),
                phase,
                message,
                null,
                -1L
        );
    }

    public BlockDiagnostic(
            BlockPhase phase,
            String message,
            Throwable cause) {

        this(
                Instant.now(),
                phase,
                message,
                cause,
                -1L
        );
    }

    public BlockDiagnostic(
            BlockPhase phase,
            String message,
            long elapsedNanos) {

        this(
                Instant.now(),
                phase,
                message,
                null,
                elapsedNanos
        );
    }

    public BlockDiagnostic(
            BlockPhase phase,
            String message,
            Throwable cause,
            long elapsedNanos) {

        this(
                Instant.now(),
                phase,
                message,
                cause,
                elapsedNanos
        );
    }

    public boolean hasElapsedTime() {
        return elapsedNanos >= 0;
    }

    public double elapsedMillis() {

        if (!hasElapsedTime()) {
            return -1.0;
        }

        return elapsedNanos / 1_000_000.0;
    }
}