package com.BaPB;

import lombok.Getter;

@Getter
final class RecentRun
{
    private final double time;
    private final String role;

    RecentRun(double time, String role)
    {
        this.time = time;
        this.role = role;
    }

    boolean isValid()
    {
        return Double.isFinite(time) && time > 0 && role != null && !role.trim().isEmpty();
    }
}
