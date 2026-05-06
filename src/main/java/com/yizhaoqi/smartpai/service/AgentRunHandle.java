package com.yizhaoqi.smartpai.service;

import reactor.core.Disposable;

import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class AgentRunHandle {

    private final String runId;
    private final String conversationId;
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicReference<Disposable> currentSubscription = new AtomicReference<>();
    private volatile Future<?> future;

    public AgentRunHandle(String runId, String conversationId) {
        this.runId = runId;
        this.conversationId = conversationId;
    }

    public String getRunId() {
        return runId;
    }

    public String getConversationId() {
        return conversationId;
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    public void setFuture(Future<?> future) {
        this.future = future;
    }

    public void setCurrentSubscription(Disposable subscription) {
        currentSubscription.set(subscription);
    }

    public void clearCurrentSubscription(Disposable subscription) {
        currentSubscription.compareAndSet(subscription, null);
    }

    public void cancel() {
        cancelled.set(true);
        Disposable subscription = currentSubscription.getAndSet(null);
        if (subscription != null && !subscription.isDisposed()) {
            subscription.dispose();
        }
        Future<?> runningFuture = future;
        if (runningFuture != null) {
            runningFuture.cancel(true);
        }
    }
}
