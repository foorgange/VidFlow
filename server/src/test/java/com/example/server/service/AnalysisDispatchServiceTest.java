package com.example.server.service;

import com.example.server.dto.AnalysisMode;
import com.example.server.dto.AnalysisTaskMsg;
import com.example.server.dto.TaskStage;
import com.example.server.dto.TaskStatus;
import com.example.server.entity.MediaFile;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.redisson.api.RRateLimiter;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AnalysisDispatchServiceTest {

    private final AiService aiService = mock(AiService.class);
    private final MediaService mediaService = mock(MediaService.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final RocketMQTemplate rocketMQ = mock(RocketMQTemplate.class);
    private final RedissonClient redisson = mock(RedissonClient.class);
    private final TaskEventService events = mock(TaskEventService.class);
    private final AnalysisDispatchService service = new AnalysisDispatchService(
            aiService, mediaService, redis, rocketMQ, redisson, events, "video-analysis-topic");

    @Test
    void publishesQueuedBeforeSendingToBroker() {
        MediaFile media = media();
        stubQuota();
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(mediaService.contentHash(1L)).thenReturn("hash");

        AnalysisDispatchService.SubmissionResult result =
                service.submit(media, "总结", null, AnalysisMode.GENERAL);

        org.junit.jupiter.api.Assertions.assertEquals(
                AnalysisDispatchService.SubmissionResult.ACCEPTED, result);
        InOrder order = inOrder(events, rocketMQ);
        order.verify(events).publishAnalysis(
                eq(1L), eq("总结"), eq(AnalysisMode.GENERAL),
                argThat(status -> status.state() == TaskStatus.State.QUEUED),
                eq(TaskStage.QUEUED));
        order.verify(rocketMQ).convertAndSend(eq("video-analysis-topic"), any(AnalysisTaskMsg.class));
    }

    @Test
    void publishesDispatchFailedWhenBrokerSendFails() {
        MediaFile media = media();
        stubQuota();
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(mediaService.contentHash(1L)).thenReturn("hash");
        doThrow(new RuntimeException("broker down"))
                .when(rocketMQ).convertAndSend(anyString(), any(Object.class));

        AnalysisDispatchService.SubmissionResult result =
                service.submit(media, "总结", null, AnalysisMode.GENERAL);

        org.junit.jupiter.api.Assertions.assertEquals(
                AnalysisDispatchService.SubmissionResult.FAILED, result);
        verify(redis).delete(anyString());
        verify(events).publishAnalysis(
                eq(1L), eq("总结"), eq(AnalysisMode.GENERAL),
                argThat(status -> status.state() == TaskStatus.State.FAILED),
                eq(TaskStage.DISPATCH_FAILED));
    }

    private void stubQuota() {
        RRateLimiter limiter = mock(RRateLimiter.class);
        when(redisson.getRateLimiter(anyString())).thenReturn(limiter);
        when(limiter.tryAcquire()).thenReturn(true);
    }

    private MediaFile media() {
        MediaFile media = new MediaFile();
        media.setId(1L);
        media.setUserId(7L);
        return media;
    }
}
