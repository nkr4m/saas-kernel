package io.saaskernel.containment.sharding;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

public final class ShuffleShardRouter {

    private ShuffleShardRouter() {}

    public static List<String> selectShard(String tenantId,
                                           Collection<String> allPods,
                                           int shardSize) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        if (allPods == null || allPods.isEmpty()) {
            throw new IllegalArgumentException("allPods must not be empty");
        }
        if (shardSize <= 0) {
            throw new IllegalArgumentException("shardSize must be > 0");
        }

        List<String> pool = new ArrayList<>(allPods);
        Collections.sort(pool); // Canonical order across all nodes
        int n = pool.size();
        int k = Math.min(shardSize, n);

        MessageDigest sha = sha256();
        for (int i = 0; i < k; i++) {
            sha.reset();
            sha.update(tenantId.getBytes(StandardCharsets.UTF_8));
            sha.update((byte) ':');
            sha.update(ByteBuffer.allocate(4).putInt(i).array());
            byte[] digest = sha.digest();
            long unsigned = Integer.toUnsignedLong(ByteBuffer.wrap(digest, 0, 4).getInt());
            int j = i + (int) (unsigned % (n - i));
            Collections.swap(pool, i, j);
        }

        return List.copyOf(pool.subList(0, k));
    }

    public static boolean isAssigned(String tenantId,
                                     String currentPodId,
                                     Collection<String> allPods,
                                     int shardSize) {
        return selectShard(tenantId, allPods, shardSize).contains(currentPodId);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}