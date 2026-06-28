package com.company.ctx.install;

import java.util.List;

public record DoctorReport(boolean healthy, List<String> checks) {
    public DoctorReport {
        checks = List.copyOf(checks);
    }

    public String render() {
        return String.join(System.lineSeparator(), checks) + System.lineSeparator();
    }
}
