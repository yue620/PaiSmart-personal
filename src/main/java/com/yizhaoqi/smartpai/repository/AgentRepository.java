package com.yizhaoqi.smartpai.repository;

import com.yizhaoqi.smartpai.model.Agent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AgentRepository extends JpaRepository<Agent, Long> {

    List<Agent> findByUserIdOrScope(Long userId, Agent.Scope scope);

    Optional<Agent> findByUserIdAndIsDefaultTrue(Long userId);

    List<Agent> findAllByUserIdAndIsDefaultTrue(Long userId);

    Optional<Agent> findByScopeAndIsDefaultTrue(Agent.Scope scope);

    List<Agent> findAllByScopeAndIsDefaultTrue(Agent.Scope scope);

    List<Agent> findByProviderId(Long providerId);

    List<Agent> findByScopeAndEnabledTrue(Agent.Scope scope);

    Optional<Agent> findByScopeAndName(Agent.Scope scope, String name);
}
