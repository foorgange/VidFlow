package com.example.server.service;

import com.example.server.entity.MediaFile;
import com.example.server.utils.MinioUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RReadWriteLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockMultipartFile;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ChunkUploadServiceTest {

    private static final String UPLOAD_ID = "1bd4f411-f4d2-4e4b-8b6e-07e032ae3bd2";
    private static final String KEY = "upload:chunked:" + UPLOAD_ID;
    private static final long USER_ID = 7L;

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final HashOperations<String, Object, Object> hashes = mock(HashOperations.class);
    private final SetOperations<String, String> sets = mock(SetOperations.class);
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final MinioUtils minio = mock(MinioUtils.class);
    private final MediaService mediaService = mock(MediaService.class);
    private final RedissonClient redisson = mock(RedissonClient.class);

    private ChunkUploadService service;

    @BeforeEach
    void setUp() {
        when(redis.opsForHash()).thenReturn(hashes);
        when(redis.opsForSet()).thenReturn(sets);
        when(redis.opsForValue()).thenReturn(values);
        service = new ChunkUploadService(redis, redisson, minio, mediaService);
    }

    @Test
    void uploadChunkReturnsEarlyWhenUploadAlreadyCompleted() throws Exception {
        MediaFile media = new MediaFile();
        media.setId(42L);
        media.setUserId(USER_ID);
        when(values.get(KEY + ":completed")).thenReturn("42");
        when(mediaService.requireOwnedMedia(42L, USER_ID)).thenReturn(media);
        MockMultipartFile chunk = new MockMultipartFile(
                "chunk", "part", "application/octet-stream", new byte[]{1, 2});

        service.uploadChunk(UPLOAD_ID, 0, 2, chunk, USER_ID);

        verifyNoInteractions(minio, redisson, hashes, sets);
    }

    @Test
    void uploadChunkHoldsSharedUploadLockAndReleasesIt() throws Exception {
        Map<Object, Object> metadata = new HashMap<>(Map.of(
                "filename", "sample.mp4", "totalChunks", "2", "userId", String.valueOf(USER_ID)));
        when(hashes.entries(KEY)).thenReturn(metadata);
        RReadWriteLock stateLock = mock(RReadWriteLock.class);
        RLock readLock = mock(RLock.class);
        when(redisson.getReadWriteLock("lock:upload:state:" + UPLOAD_ID)).thenReturn(stateLock);
        when(stateLock.readLock()).thenReturn(readLock);
        when(readLock.tryLock(30, TimeUnit.SECONDS)).thenReturn(true);
        when(readLock.isHeldByCurrentThread()).thenReturn(true);
        MockMultipartFile chunk = new MockMultipartFile(
                "chunk", "part", "application/octet-stream", new byte[]{1, 2});

        service.uploadChunk(UPLOAD_ID, 0, 2, chunk, USER_ID);

        verify(minio).uploadObject(
                eq("chunk-uploads/" + UPLOAD_ID + "/part-0"),
                any(InputStream.class),
                eq(2L),
                eq("application/octet-stream"));
        verify(sets).add(KEY + ":parts", "0");
        verify(readLock).unlock();
    }
}
