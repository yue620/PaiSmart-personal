package com.yizhaoqi.smartpai.service;

@FunctionalInterface
public interface AgentEventPublisher {

    void publish(AgentEvent event);
}
