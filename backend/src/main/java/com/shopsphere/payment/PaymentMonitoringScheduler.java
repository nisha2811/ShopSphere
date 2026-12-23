package com.shopsphere.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentMonitoringScheduler {
    private static final Logger log = LoggerFactory.getLogger(PaymentMonitoringScheduler.class);
    private final PaymentOperationsService operations;
    public PaymentMonitoringScheduler(PaymentOperationsService operations) { this.operations=operations; }
    @Scheduled(fixedDelayString = "${app.payment.monitor-scan-ms:60000}")
    public void reportPaymentAnomalies() {
        var metrics=operations.metrics();
        int unprocessed=((Number)metrics.get("unprocessedWebhookEvents")).intValue();
        int pendingRefunds=((Number)metrics.get("pendingRefunds")).intValue();
        int failedRefunds=((Number)metrics.get("failedRefunds")).intValue();
        if (unprocessed > 0 || pendingRefunds > 0 || failedRefunds > 0) log.warn("ShopSphere payment attention required: {} unprocessed webhook events, {} pending refunds, {} failed refunds", unprocessed, pendingRefunds, failedRefunds);
    }
}
