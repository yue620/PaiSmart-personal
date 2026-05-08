package com.yizhaoqi.smartpai.repository;

import com.yizhaoqi.smartpai.model.Conversation;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface ConversationRepository extends JpaRepository<Conversation, Long> {

    /**
     * 根据用户 ID 和时间范围查询对话记录。
     *
     * @param userId 用户 ID
     * @param startDate 起始日期（可选）
     * @param endDate 结束日期（可选）
     * @return 符合条件的对话记录列表
     */
    List<Conversation> findByUserIdAndTimestampBetween(Long userId, LocalDateTime startDate, LocalDateTime endDate);

    /**
     * 根据用户 ID 查询所有对话记录。
     *
     * @param userId 用户 ID
     * @return 符合条件的对话记录列表
     */
    List<Conversation> findByUserId(Long userId);
    
    /**
     * 根据时间范围查询所有对话记录。
     *
     * @param startDate 起始日期
     * @param endDate 结束日期
     * @return 符合条件的对话记录列表
     */
    List<Conversation> findByTimestampBetween(LocalDateTime startDate, LocalDateTime endDate);

    /**
     * 根据会话Id查询聊天记录(用于Redis失效)
     * 按时间升序,支持分页
     *
     * @param conversationId
     * @param pageable
     * @return
     */
    List<Conversation> findByConversationIdOrderByTimestampDesc(String conversationId, Pageable pageable);

    /**
     * 查询当前会话的记录数
     * 首次聊天的话生成标题
     * @param conversationId
     * @return
     */
    long countByConversationId(String conversationId);

    /**
     * 查询用户的会话列表用于前端展示
     * @param userId 用户ID（数据库主键）
     * @return [conversationId,title,lastUpdate]
     */
    @Query("select distinct c.conversationId, c.title, max(c.timestamp) as lastUpdate " +
            "from Conversation c " +
            "where c.user.id = :userId and c.title is not null " +
            "group by c.conversationId, c.title " +
            "order by lastUpdate desc")
    List<Object[]> findUserConversationList(@Param("userId") Long userId);

    @Query("select distinct c.conversationId, c.title, max(c.timestamp) as lastUpdate " +
            "from Conversation c " +
            "where c.user.id = :userId and c.agentId = :agentId and c.title is not null " +
            "group by c.conversationId, c.title " +
            "order by lastUpdate desc")
    List<Object[]> findUserConversationListByAgent(@Param("userId") Long userId, @Param("agentId") Long agentId);

    void deleteByAgentId(Long agentId);
}
