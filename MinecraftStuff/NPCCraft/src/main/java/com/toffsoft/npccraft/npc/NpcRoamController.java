package com.toffsoft.npccraft.npc;

import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Handles optional random roaming within a configured 3D block cube for server-side NPCs.
 *
 * When no roam area is set on an NPC, it stands still. When enabled, the NPC periodically
 * picks a walkable block inside its bounding cube, strolls smoothly toward it (handling
 * 1-block elevation changes and avoiding walls/cliffs), and pauses briefly before picking
 * the next point.
 */
public final class NpcRoamController {
    private static final String KEY_ROAM_ENABLED = "roam_enabled";
    private static final String KEY_MIN_X = "roam_min_x";
    private static final String KEY_MIN_Y = "roam_min_y";
    private static final String KEY_MIN_Z = "roam_min_z";
    private static final String KEY_MAX_X = "roam_max_x";
    private static final String KEY_MAX_Y = "roam_max_y";
    private static final String KEY_MAX_Z = "roam_max_z";

    private static final double WALK_SPEED = 0.11; // Blocks per tick (~2.2 blocks/sec relaxed walk)
    private static final double ARRIVE_DIST_SQR = 0.04; // Within 0.2 blocks
    private static final double VIEW_RANGE_SQR = 64.0 * 64.0;
    private static final int MIN_PAUSE_TICKS = 40;  // 2 seconds
    private static final int MAX_PAUSE_TICKS = 140; // 7 seconds
    private static final int MAX_TARGET_TICKS = 240; // 12 seconds timeout if stuck

    private static final Random RANDOM = new Random();
    private static final Map<UUID, RoamState> STATES = new ConcurrentHashMap<>();
    private static final Map<UUID, BlockPos> PENDING_POS1 = new ConcurrentHashMap<>();
    private static final Map<UUID, BlockPos> PENDING_POS2 = new ConcurrentHashMap<>();

    public record RoamBounds(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }

        public String format() {
            return String.format("[%d, %d, %d] to [%d, %d, %d]", minX, minY, minZ, maxX, maxY, maxZ);
        }
    }

    private static final class RoamState {
        @Nullable Vec3 targetPos;
        int pauseTicks = 20;
        int moveTicks = 0;
    }

    private NpcRoamController() {}

    public static void clearState() {
        STATES.clear();
        PENDING_POS1.clear();
        PENDING_POS2.clear();
    }

    public static void removeState(UUID anchorUuid) {
        STATES.remove(anchorUuid);
        PENDING_POS1.remove(anchorUuid);
        PENDING_POS2.remove(anchorUuid);
    }

    /**
     * Records corner 1 for an NPC's roam cube. If corner 2 is already set,
     * activates the roam cube immediately and returns the resulting bounds.
     */
    public static Optional<RoamBounds> setCorner1(Entity anchor, BlockPos pos) {
        PENDING_POS1.put(anchor.getUUID(), pos.immutable());
        BlockPos pos2 = PENDING_POS2.get(anchor.getUUID());
        if (pos2 != null) {
            setRoamArea(anchor, pos, pos2);
            return getRoamBounds(anchor);
        }
        return Optional.empty();
    }

    /**
     * Records corner 2 for an NPC's roam cube. If corner 1 is already set,
     * activates the roam cube immediately and returns the resulting bounds.
     */
    public static Optional<RoamBounds> setCorner2(Entity anchor, BlockPos pos) {
        PENDING_POS2.put(anchor.getUUID(), pos.immutable());
        BlockPos pos1 = PENDING_POS1.get(anchor.getUUID());
        if (pos1 != null) {
            setRoamArea(anchor, pos1, pos);
            return getRoamBounds(anchor);
        }
        return Optional.empty();
    }

    public static void setRoamArea(Entity anchor, BlockPos corner1, BlockPos corner2) {
        int minX = Math.min(corner1.getX(), corner2.getX());
        int minY = Math.min(corner1.getY(), corner2.getY());
        int minZ = Math.min(corner1.getZ(), corner2.getZ());
        int maxX = Math.max(corner1.getX(), corner2.getX());
        int maxY = Math.max(corner1.getY(), corner2.getY());
        int maxZ = Math.max(corner1.getZ(), corner2.getZ());

        CompoundTag data = NpcManager.getOrCreateNpcTag(anchor);
        data.putBoolean(KEY_ROAM_ENABLED, true);
        data.putInt(KEY_MIN_X, minX);
        data.putInt(KEY_MIN_Y, minY);
        data.putInt(KEY_MIN_Z, minZ);
        data.putInt(KEY_MAX_X, maxX);
        data.putInt(KEY_MAX_Y, maxY);
        data.putInt(KEY_MAX_Z, maxZ);
        NpcManager.saveNpcTag(anchor, data);

        // Reset runtime state so it starts roaming promptly
        RoamState state = new RoamState();
        state.pauseTicks = 10;
        STATES.put(anchor.getUUID(), state);
    }

    public static void clearRoamArea(Entity anchor) {
        CompoundTag data = NpcManager.getOrCreateNpcTag(anchor);
        data.putBoolean(KEY_ROAM_ENABLED, false);
        NpcManager.saveNpcTag(anchor, data);
        STATES.remove(anchor.getUUID());
    }

    public static Optional<RoamBounds> getRoamBounds(Entity anchor) {
        CompoundTag data = NpcManager.getOrCreateNpcTag(anchor);
        if (!data.getBooleanOr(KEY_ROAM_ENABLED, false)) {
            return Optional.empty();
        }
        return Optional.of(new RoamBounds(
            data.getIntOr(KEY_MIN_X, 0),
            data.getIntOr(KEY_MIN_Y, 0),
            data.getIntOr(KEY_MIN_Z, 0),
            data.getIntOr(KEY_MAX_X, 0),
            data.getIntOr(KEY_MAX_Y, 0),
            data.getIntOr(KEY_MAX_Z, 0)
        ));
    }

    public static void tickLevel(ServerLevel level) {
        if (level.players().isEmpty()) {
            return;
        }

        for (Entity entity : level.getAllEntities()) {
            if (!NpcManager.isPlayerNpc(entity) || entity.isRemoved()) {
                continue;
            }
            Optional<RoamBounds> boundsOpt = getRoamBounds(entity);
            if (boundsOpt.isEmpty()) {
                continue;
            }
            tickNpc(level, entity, boundsOpt.get());
        }
    }

    private static void tickNpc(ServerLevel level, Entity anchor, RoamBounds bounds) {
        RoamState state = STATES.computeIfAbsent(anchor.getUUID(), id -> new RoamState());

        // Wait while paused
        if (state.targetPos == null) {
            if (state.pauseTicks > 0) {
                state.pauseTicks--;
                return;
            }
            state.targetPos = pickRandomWalkableTarget(level, bounds);
            state.moveTicks = 0;
            if (state.targetPos == null) {
                state.pauseTicks = MIN_PAUSE_TICKS;
            }
            return;
        }

        state.moveTicks++;
        if (state.moveTicks > MAX_TARGET_TICKS) {
            finishMove(level, anchor, state);
            return;
        }

        double curX = anchor.getX();
        double curY = anchor.getY();
        double curZ = anchor.getZ();

        double dx = state.targetPos.x - curX;
        double dz = state.targetPos.z - curZ;
        double horizDistSqr = dx * dx + dz * dz;

        if (horizDistSqr <= ARRIVE_DIST_SQR) {
            finishMove(level, anchor, state);
            return;
        }

        double horizDist = Math.sqrt(horizDistSqr);
        double step = Math.min(WALK_SPEED, horizDist);
        double stepX = (dx / horizDist) * step;
        double stepZ = (dz / horizDist) * step;

        double nextX = curX + stepX;
        double nextZ = curZ + stepZ;
        int nextBlockX = Mth.floor(nextX);
        int curBlockY = Mth.floor(curY);
        int nextBlockZ = Mth.floor(nextZ);

        // Determine valid Y at next position (same level, step up 1, or step down 1)
        int targetY;
        if (isWalkableAt(level, nextBlockX, curBlockY, nextBlockZ)
            && bounds.contains(nextBlockX, curBlockY, nextBlockZ)) {
            targetY = curBlockY;
        } else if (isWalkableAt(level, nextBlockX, curBlockY + 1, nextBlockZ)
            && bounds.contains(nextBlockX, curBlockY + 1, nextBlockZ)) {
            targetY = curBlockY + 1;
        } else if (isWalkableAt(level, nextBlockX, curBlockY - 1, nextBlockZ)
            && bounds.contains(nextBlockX, curBlockY - 1, nextBlockZ)) {
            targetY = curBlockY - 1;
        } else {
            // Obstacle or boundary hit — stop and pick a new destination after a short pause
            finishMove(level, anchor, state);
            return;
        }

        double nextY = targetY;
        double stepY = nextY - curY;
        float yaw = (float) (Math.atan2(-dx, dz) * (180.0 / Math.PI));

        // Update anchor position & persisted yaw
        anchor.setPos(nextX, nextY, nextZ);
        anchor.setYRot(yaw);
        anchor.setXRot(0.0F);
        NpcManager.updateStoredRotation(anchor, yaw, 0.0F);

        // Update fake player and broadcast smooth relative movement packet (triggers walk animation!)
        ServerPlayer fakePlayer = NpcManager.getOrCreateFakePlayer(level, anchor);
        fakePlayer.setPos(nextX, nextY, nextZ);
        fakePlayer.setYRot(yaw);
        fakePlayer.setXRot(0.0F);
        fakePlayer.setYHeadRot(yaw);
        fakePlayer.setYBodyRot(yaw);

        short xa = (short) Mth.clamp(Math.round(stepX * 4096.0), Short.MIN_VALUE, Short.MAX_VALUE);
        short ya = (short) Mth.clamp(Math.round(stepY * 4096.0), Short.MIN_VALUE, Short.MAX_VALUE);
        short za = (short) Mth.clamp(Math.round(stepZ * 4096.0), Short.MIN_VALUE, Short.MAX_VALUE);
        byte yRotByte = (byte) Mth.floor(yaw * 256.0F / 360.0F);

        ClientboundMoveEntityPacket.PosRot movePacket = new ClientboundMoveEntityPacket.PosRot(
            fakePlayer.getId(), xa, ya, za, yRotByte, (byte) 0, true
        );
        ClientboundRotateHeadPacket headPacket = new ClientboundRotateHeadPacket(fakePlayer, yRotByte);

        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(anchor) <= VIEW_RANGE_SQR) {
                viewer.connection.send(movePacket);
                viewer.connection.send(headPacket);
            }
        }
    }

    private static void finishMove(ServerLevel level, Entity anchor, RoamState state) {
        state.targetPos = null;
        state.moveTicks = 0;
        state.pauseTicks = MIN_PAUSE_TICKS + RANDOM.nextInt(MAX_PAUSE_TICKS - MIN_PAUSE_TICKS + 1);

        // Snap exact position on clients when stopping to prevent any cumulative rounding drift
        ServerPlayer fakePlayer = NpcManager.getOrCreateFakePlayer(level, anchor);
        ClientboundEntityPositionSyncPacket syncPacket = ClientboundEntityPositionSyncPacket.of(fakePlayer);
        byte yRotByte = (byte) Mth.floor(fakePlayer.getYHeadRot() * 256.0F / 360.0F);
        ClientboundRotateHeadPacket headPacket = new ClientboundRotateHeadPacket(fakePlayer, yRotByte);

        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(anchor) <= VIEW_RANGE_SQR) {
                viewer.connection.send(syncPacket);
                viewer.connection.send(headPacket);
            }
        }
    }

    @Nullable
    private static Vec3 pickRandomWalkableTarget(ServerLevel level, RoamBounds bounds) {
        int spanX = bounds.maxX - bounds.minX + 1;
        int spanZ = bounds.maxZ - bounds.minZ + 1;

        for (int attempt = 0; attempt < 15; attempt++) {
            int x = bounds.minX + RANDOM.nextInt(spanX);
            int z = bounds.minZ + RANDOM.nextInt(spanZ);

            // Scan from top to bottom inside the cube for a walkable surface
            for (int y = bounds.maxY; y >= bounds.minY; y--) {
                if (isWalkableAt(level, x, y, z)) {
                    return new Vec3(x + 0.5, y, z + 0.5);
                }
            }
        }
        return null;
    }

    private static boolean isWalkableAt(ServerLevel level, int x, int y, int z) {
        BlockPos feetPos = new BlockPos(x, y, z);
        if (!level.isLoaded(feetPos)) {
            return false;
        }
        BlockPos belowPos = feetPos.below();
        BlockPos headPos = feetPos.above();

        BlockState below = level.getBlockState(belowPos);
        BlockState feet = level.getBlockState(feetPos);
        BlockState head = level.getBlockState(headPos);

        boolean solidFloor = !below.getCollisionShape(level, belowPos).isEmpty() && below.getFluidState().isEmpty();
        boolean clearFeet = feet.getCollisionShape(level, feetPos).isEmpty() && feet.getFluidState().isEmpty();
        boolean clearHead = head.getCollisionShape(level, headPos).isEmpty() && head.getFluidState().isEmpty();

        return solidFloor && clearFeet && clearHead;
    }
}
