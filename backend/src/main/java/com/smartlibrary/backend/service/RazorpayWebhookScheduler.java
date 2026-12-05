package com.smartlibrary.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled poller draining the durable Razorpay webhook inbox and enforcing retention cleanup.
 */
@Component
public class RazorpayWebhookScheduler {

    private static final Logger log = LoggerFactory.getLogger(RazorpayWebhookScheduler.class);

    private final RazorpayWebhookWorkerService workerService;

    public RazorpayWebhookScheduler(RazorpayWebhookWorkerService workerService) {
        this.workerService = workerService;
    }

    @Scheduled(fixedDelayString = "${app.payments.razorpay.webhook-poll-interval-ms:5000}")
    public void runWebhookPollCycle() {
        try {
            workerService.pollAndProcess();
        } catch (Exception ex) {
            log.error("Razorpay webhook worker poll cycle failed cleanly", ex);
        }
    }
}
