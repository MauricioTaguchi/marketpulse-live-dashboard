package com.mauricio.marketpulse.api;

import com.mauricio.marketpulse.observability.SystemStatusService;
import com.mauricio.marketpulse.observability.SystemStatusSnapshot;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/system")
public class SystemStatusController {

    private final SystemStatusService statusService;

    public SystemStatusController(SystemStatusService statusService) {
        this.statusService = statusService;
    }

    @GetMapping("/status")
    public SystemStatusSnapshot status() {
        return statusService.snapshot();
    }
}
