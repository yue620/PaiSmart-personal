package com.yizhaoqi.smartpai.repository;

import com.yizhaoqi.smartpai.model.ModelProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ModelProviderRepository extends JpaRepository<ModelProvider, Long> {

    List<ModelProvider> findByUserIdOrScope(Long userId, ModelProvider.Scope scope);

    List<ModelProvider> findByUserIdAndEnabledTrue(Long userId);

    Optional<ModelProvider> findByScopeAndName(ModelProvider.Scope scope, String name);
}
