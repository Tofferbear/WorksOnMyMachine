package com.toffsoft.npccraft.npc;

import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Handles optional random roaming within a configured 3D block cube for server-side NPCs.
 *
 * When no roam area is set on an NPC, it stands still. When enabled, the NPC periodically
 * picks a walkable block inside its bounding cube, strolls smoothly toward it (handling
 * slabs, stairs, 1-block elevation changes, and automatically opening/closing wooden doors
 * and fence gates), and pauses briefly before picking the next point.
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
    private static final double PLAYER_HALF_WIDTH = 0.28; // Keeps clear of walls while fitting comfortably through 1-block doorways/paths
    private static final double MAX_STEP_UP = 1.05;
    private static final double MAX_STEP_DOWN = 1.1;
    private static final int MIN_PAUSE_TICKS = 40;  // 2 seconds
    private static final int MAX_PAUSE_TICKS = 140; // 7 seconds
    private static final int MAX_TARGET_TICKS = 240; // 12 seconds timeout if stuck
    private static final long DOOR_CLOSE_DELAY_TICKS = 40L; // 2 seconds

    private static final Random RANDOM = new Random();
    private static final Map<UUID, RoamState> STATES = new ConcurrentHashMap<>();
    private static final Map<UUID, BlockPos> PENDING_POS1 = new ConcurrentHashMap<>();
    private static final Map<UUID, BlockPos> PENDING_POS2 = new ConcurrentHashMap<>();
    private static final Map<DoorKey, Long> PENDING_DOOR_CLOSES = new ConcurrentHashMap<>();

    private record DoorKey(ResourceKey<Level> dimension, BlockPos pos) {}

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
        PENDING_DOOR_CLOSES.clear();
    }

    public static void removeState(UUID anchorUuid) {
        STATES.remove(anchorUuid);
        PENDING_POS1.remove(anchorUuid);
        PENDING_POS2.remove(anchorUuid);
    }

    public static void resetTarget(UUID anchorUuid) {
        RoamState state = STATES.get(anchorUuid);
        if (state != null) {
            state.targetPos = null;
            state.moveTicks = 0;
            state.pauseTicks = MIN_PAUSE_TICKS;
        }
    }

    /**
     * Records corner 1 for an NPC by UUID (works even if the NPC's chunk is currently unloaded).
     * If corner 2 is already set, returns the completed {@link RoamBounds}.
     */
    public static Optional<RoamBounds> recordCorner1(UUID anchorUuid, BlockPos pos) {
        PENDING_POS1.put(anchorUuid, pos.immutable());
        BlockPos pos2 = PENDING_POS2.get(anchorUuid);
        if (pos2 != null) {
            return Optional.of(makeBounds(pos, pos2));
        }
        return Optional.empty();
    }

    /**
     * Records corner 2 for an NPC by UUID (works even if the NPC's chunk is currently unloaded).
     * If corner 1 is already set, returns the completed {@link RoamBounds}.
     */
    public static Optional<RoamBounds> recordCorner2(UUID anchorUuid, BlockPos pos) {
        PENDING_POS2.put(anchorUuid, pos.immutable());
        BlockPos pos1 = PENDING_POS1.get(anchorUuid);
        if (pos1 != null) {
            return Optional.of(makeBounds(pos1, pos));
        }
        return Optional.empty();
    }

    public static RoamBounds makeBounds(BlockPos corner1, BlockPos corner2) {
        return new RoamBounds(
            Math.min(corner1.getX(), corner2.getX()),
            Math.min(corner1.getY(), corner2.getY()),
            Math.min(corner1.getZ(), corner2.getZ()),
            Math.max(corner1.getX(), corner2.getX()),
            Math.max(corner1.getY(), corner2.getY()),
            Math.max(corner1.getZ(), corner2.getZ())
        );
    }

    /**
     * Records corner 1 for an NPC's roam cube. If corner 2 is already set,
     * activates the roam cube immediately and returns the resulting bounds.
     */
    public static Optional<RoamBounds> setCorner1(Entity anchor, BlockPos pos) {
        Optional<RoamBounds> completed = recordCorner1(anchor.getUUID(), pos);
        if (completed.isPresent()) {
            RoamBounds b = completed.get();
            setRoamArea(anchor, new BlockPos(b.minX(), b.minY(), b.minZ()), new BlockPos(b.maxX(), b.maxY(), b.maxZ()));
        }
        return completed;
    }

    /**
     * Records corner 2 for an NPC's roam cube. If corner 1 is already set,
     * activates the roam cube immediately and returns the resulting bounds.
     */
    public static Optional<RoamBounds> setCorner2(Entity anchor, BlockPos pos) {
        Optional<RoamBounds> completed = recordCorner2(anchor.getUUID(), pos);
        if (completed.isPresent()) {
            RoamBounds b = completed.get();
            setRoamArea(anchor, new BlockPos(b.minX(), b.minY(), b.minZ()), new BlockPos(b.maxX(), b.maxY(), b.maxZ()));
        }
        return completed;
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
        tickPendingDoorCloses(level);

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
            state.targetPos = pickRandomWalkableTarget(level, anchor, bounds);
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

        // If the NPC is currently touching/clipped into a wall corner (e.g. spawned next to a block),
        // gently nudge it toward the center of its current block first so it can walk out cleanly.
        boolean currentlyClipped = !isFootprintClear(level, curX, curY, curZ);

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

        // Try full step first, then slide along X or Z if brushing a wall corner
        OptionalDouble nextSurfaceY = tryStepWithFootprint(level, bounds, curX, curZ, nextX, nextZ, curY, currentlyClipped);
        if (nextSurfaceY.isEmpty() && Math.abs(stepX) > 1e-4 && Math.abs(stepZ) > 1e-4) {
            OptionalDouble slideX = tryStepWithFootprint(level, bounds, curX, curZ, nextX, curZ, curY, currentlyClipped);
            if (slideX.isPresent()) {
                nextZ = curZ;
                stepZ = 0.0;
                nextSurfaceY = slideX;
            } else {
                OptionalDouble slideZ = tryStepWithFootprint(level, bounds, curX, curZ, curX, nextZ, curY, currentlyClipped);
                if (slideZ.isPresent()) {
                    nextX = curX;
                    stepX = 0.0;
                    nextSurfaceY = slideZ;
                }
            }
        }

        // Last-resort un-wedge: if still clipped and blocked, step directly toward the center of the current block
        if (nextSurfaceY.isEmpty() && currentlyClipped) {
            double centerX = Mth.floor(curX) + 0.5;
            double centerZ = Mth.floor(curZ) + 0.5;
            double cdx = centerX - curX;
            double cdz = centerZ - curZ;
            double cdist = Math.sqrt(cdx * cdx + cdz * cdz);
            if (cdist > 0.02) {
                double cstep = Math.min(WALK_SPEED, cdist);
                stepX = (cdx / cdist) * cstep;
                stepZ = (cdz / cdist) * cstep;
                nextX = curX + stepX;
                nextZ = curZ + stepZ;
                nextSurfaceY = findBestStepSurfaceY(level, bounds, Mth.floor(nextX), Mth.floor(curY), Mth.floor(nextZ), curY);
            }
        }

        if (nextSurfaceY.isEmpty()) {
            // Wall or boundary hit — stop cleanly and pick a new open destination
            finishMove(level, anchor, state);
            return;
        }

        int nextBlockX = Mth.floor(nextX);
        int nextBlockZ = Mth.floor(nextZ);
        double nextY = nextSurfaceY.getAsDouble();
        double stepY = nextY - curY;
        float yaw = (float) (Math.atan2(-stepX, stepZ) * (180.0 / Math.PI));

        // Open any wooden door or fence gate we are stepping into
        int nextFeetY = Mth.floor(nextY);
        openDoorOrGateIfNeeded(level, anchor, new BlockPos(nextBlockX, nextFeetY, nextBlockZ));
        openDoorOrGateIfNeeded(level, anchor, new BlockPos(nextBlockX, nextFeetY + 1, nextBlockZ));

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

        byte yRotByte = (byte) Mth.floor(yaw * 256.0F / 360.0F);
        ClientboundRotateHeadPacket headPacket = new ClientboundRotateHeadPacket(fakePlayer, yRotByte);

        //? if >=26.3 {
        /*ClientboundEntityPositionSyncPacket movePacket = ClientboundEntityPositionSyncPacket.of(fakePlayer);*/
        //?} else {
        short xa = (short) Mth.clamp(Math.round(stepX * 4096.0), Short.MIN_VALUE, Short.MAX_VALUE);
        short ya = (short) Mth.clamp(Math.round(stepY * 4096.0), Short.MIN_VALUE, Short.MAX_VALUE);
        short za = (short) Mth.clamp(Math.round(stepZ * 4096.0), Short.MIN_VALUE, Short.MAX_VALUE);

        ClientboundMoveEntityPacket.PosRot movePacket = new ClientboundMoveEntityPacket.PosRot(
            fakePlayer.getId(), xa, ya, za, yRotByte, (byte) 0, true
        );
        //?}

        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(anchor) <= VIEW_RANGE_SQR) {
                viewer.connection.send(movePacket);
                viewer.connection.send(headPacket);
            }
        }
    }

    private static OptionalDouble tryStepWithFootprint(
        ServerLevel level,
        RoamBounds bounds,
        double curX,
        double curZ,
        double nextX,
        double nextZ,
        double curY,
        boolean currentlyClipped
    ) {
        int nextBlockX = Mth.floor(nextX);
        int curBlockY = Mth.floor(curY);
        int nextBlockZ = Mth.floor(nextZ);

        OptionalDouble surfaceOpt = findBestStepSurfaceY(level, bounds, nextBlockX, curBlockY, nextBlockZ, curY);
        if (surfaceOpt.isEmpty()) {
            return OptionalDouble.empty();
        }

        double nextY = surfaceOpt.getAsDouble();
        if (isFootprintClear(level, nextX, nextY, nextZ)) {
            return surfaceOpt;
        }

        // If the NPC was already clipped into a corner, allow steps that reduce blocked footprint corners
        // or move closer to the open center of the target block so it can walk out cleanly.
        if (currentlyClipped) {
            int curBlocked = countBlockedFootprintCorners(level, curX, curY, curZ);
            int nextBlocked = countBlockedFootprintCorners(level, nextX, nextY, nextZ);
            if (nextBlocked < curBlocked) {
                return surfaceOpt;
            }
            double centerX = nextBlockX + 0.5;
            double centerZ = nextBlockZ + 0.5;
            double curDistToCenter = (curX - centerX) * (curX - centerX) + (curZ - centerZ) * (curZ - centerZ);
            double nextDistToCenter = (nextX - centerX) * (nextX - centerX) + (nextZ - centerZ) * (nextZ - centerZ);
            if (nextBlocked <= curBlocked && nextDistToCenter < curDistToCenter) {
                return surfaceOpt;
            }
        }
        return OptionalDouble.empty();
    }

    /**
     * Checks all 4 corners of the NPC's horizontal player bounding box against solid walls
     * (at feet and head height) so the NPC never clips halfway into walls or fences.
     */
    private static boolean isFootprintClear(ServerLevel level, double x, double y, double z) {
        return countBlockedFootprintCorners(level, x, y, z) == 0;
    }

    private static int countBlockedFootprintCorners(ServerLevel level, double x, double y, double z) {
        // Sample slightly above standing surface so slabs/carpets beneath feet aren't treated as walls
        int feetY = Mth.floor(y + 0.15);
        int headY = Mth.floor(y + 1.55);
        int blocked = 0;

        double[] offsets = { -PLAYER_HALF_WIDTH, PLAYER_HALF_WIDTH };
        for (double ox : offsets) {
            for (double oz : offsets) {
                int bx = Mth.floor(x + ox);
                int bz = Mth.floor(z + oz);
                BlockPos feetPos = new BlockPos(bx, feetY, bz);
                BlockPos headPos = new BlockPos(bx, headY, bz);
                if (!level.isLoaded(feetPos)
                    || !isPassableOrOpenable(level, feetPos)
                    || !isPassableOrOpenable(level, headPos)) {
                    blocked++;
                }
            }
        }
        return blocked;
    }

    private static OptionalDouble findBestStepSurfaceY(
        ServerLevel level,
        RoamBounds bounds,
        int x,
        int baseY,
        int z,
        double curY
    ) {
        double bestY = Double.NaN;
        double bestDiff = Double.MAX_VALUE;

        // Check baseY, baseY + 1, and baseY - 1 for slabs, stairs, or full blocks
        int[] offsets = { 0, 1, -1 };
        for (int dy : offsets) {
            int checkY = baseY + dy;
            if (!bounds.contains(x, checkY, z)) {
                continue;
            }
            OptionalDouble surfaceOpt = getSurfaceY(level, x, checkY, z);
            if (surfaceOpt.isEmpty()) {
                continue;
            }
            double surfaceY = surfaceOpt.getAsDouble();
            double deltaY = surfaceY - curY;
            if (deltaY > MAX_STEP_UP || deltaY < -MAX_STEP_DOWN) {
                continue;
            }
            double absDiff = Math.abs(deltaY);
            if (absDiff < bestDiff) {
                bestDiff = absDiff;
                bestY = surfaceY;
            }
        }

        return Double.isNaN(bestY) ? OptionalDouble.empty() : OptionalDouble.of(bestY);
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
    private static Vec3 pickRandomWalkableTarget(ServerLevel level, Entity anchor, RoamBounds bounds) {
        // For large roam cubes, pick targets within 24 blocks of the NPC (clamped to bounds)
        // so the NPC explores loaded chunks smoothly without failing on unloaded far corners.
        int anchorX = Mth.floor(anchor.getX());
        int anchorZ = Mth.floor(anchor.getZ());
        int localMinX = Math.max(bounds.minX, anchorX - 24);
        int localMaxX = Math.min(bounds.maxX, anchorX + 24);
        int localMinZ = Math.max(bounds.minZ, anchorZ - 24);
        int localMaxZ = Math.min(bounds.maxZ, anchorZ + 24);

        int useMinX = localMinX <= localMaxX ? localMinX : bounds.minX;
        int useMaxX = localMinX <= localMaxX ? localMaxX : bounds.maxX;
        int useMinZ = localMinZ <= localMaxZ ? localMinZ : bounds.minZ;
        int useMaxZ = localMinZ <= localMaxZ ? localMaxZ : bounds.maxZ;

        int spanX = useMaxX - useMinX + 1;
        int spanZ = useMaxZ - useMinZ + 1;

        for (int attempt = 0; attempt < 25; attempt++) {
            int x = useMinX + RANDOM.nextInt(spanX);
            int z = useMinZ + RANDOM.nextInt(spanZ);

            // Scan from top to bottom inside the cube for a walkable surface
            for (int y = bounds.maxY; y >= bounds.minY; y--) {
                OptionalDouble surfaceY = getSurfaceY(level, x, y, z);
                if (surfaceY.isPresent()) {
                    return new Vec3(x + 0.5, surfaceY.getAsDouble(), z + 0.5);
                }
            }
        }
        return null;
    }

    /**
     * Returns the exact Y height an NPC can stand on at (x, y, z), supporting full blocks,
     * bottom slabs, stairs, carpets, and traversable wooden doors / fence gates.
     */
    private static OptionalDouble getSurfaceY(ServerLevel level, int x, int y, int z) {
        BlockPos feetPos = new BlockPos(x, y, z);
        if (!level.isLoaded(feetPos)) {
            return OptionalDouble.empty();
        }

        BlockPos headPos = feetPos.above();
        BlockState feet = level.getBlockState(feetPos);

        // Case 1: feet block itself is a low solid surface (e.g., bottom slab, carpet, snow layer)
        if (!(feet.getBlock() instanceof DoorBlock) && !(feet.getBlock() instanceof FenceGateBlock)
            && feet.getFluidState().isEmpty()) {
            VoxelShape feetShape = feet.getCollisionShape(level, feetPos);
            if (!feetShape.isEmpty()) {
                double topOffset = feetShape.max(Direction.Axis.Y);
                if (topOffset > 0.0 && topOffset <= 0.55) {
                    if (isPassableOrOpenable(level, headPos) && isPassableOrOpenable(level, headPos.above())) {
                        return OptionalDouble.of(y + topOffset);
                    }
                }
                return OptionalDouble.empty();
            }
        }

        // Case 2: feet and head are passable (or openable wooden door/gate), standing on block below
        if (!isPassableOrOpenable(level, feetPos) || !isPassableOrOpenable(level, headPos)) {
            return OptionalDouble.empty();
        }

        BlockPos belowPos = feetPos.below();
        BlockState below = level.getBlockState(belowPos);
        if (!below.getFluidState().isEmpty()
            || below.getBlock() instanceof DoorBlock
            || below.getBlock() instanceof FenceGateBlock) {
            return OptionalDouble.empty();
        }

        VoxelShape belowShape = below.getCollisionShape(level, belowPos);
        if (belowShape.isEmpty()) {
            return OptionalDouble.empty();
        }

        double belowTop = belowShape.max(Direction.Axis.Y);
        if (belowTop <= 0.0) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(belowPos.getY() + belowTop);
    }

    private static boolean isPassableOrOpenable(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.getFluidState().isEmpty()) {
            return false;
        }
        if (state.getBlock() instanceof DoorBlock door) {
            return door.isOpen(state) || door.type().canOpenByHand();
        }
        if (state.getBlock() instanceof FenceGateBlock) {
            return true;
        }
        return state.getCollisionShape(level, pos).isEmpty();
    }

    private static void openDoorOrGateIfNeeded(ServerLevel level, Entity anchor, BlockPos pos) {
        if (!level.isLoaded(pos)) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof DoorBlock door) {
            if (door.type().canOpenByHand() && !door.isOpen(state)) {
                door.setOpen(anchor, level, state, pos, true);
                PENDING_DOOR_CLOSES.put(
                    new DoorKey(level.dimension(), pos.immutable()),
                    level.getGameTime() + DOOR_CLOSE_DELAY_TICKS
                );
            }
        } else if (state.getBlock() instanceof FenceGateBlock) {
            if (!state.getValue(FenceGateBlock.OPEN)) {
                level.setBlock(pos, state.setValue(FenceGateBlock.OPEN, true), 10);
                level.playSound(null, pos, SoundEvents.FENCE_GATE_OPEN, SoundSource.BLOCKS, 1.0F, 1.0F);
                PENDING_DOOR_CLOSES.put(
                    new DoorKey(level.dimension(), pos.immutable()),
                    level.getGameTime() + DOOR_CLOSE_DELAY_TICKS
                );
            }
        }
    }

    private static void tickPendingDoorCloses(ServerLevel level) {
        if (PENDING_DOOR_CLOSES.isEmpty()) {
            return;
        }
        long now = level.getGameTime();
        ResourceKey<Level> dim = level.dimension();

        Iterator<Map.Entry<DoorKey, Long>> it = PENDING_DOOR_CLOSES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<DoorKey, Long> entry = it.next();
            DoorKey key = entry.getKey();
            if (!key.dimension().equals(dim) || now < entry.getValue()) {
                continue;
            }

            BlockPos pos = key.pos();
            if (!level.isLoaded(pos)) {
                it.remove();
                continue;
            }

            // Delay closing if any player or NPC is still standing inside the doorway
            AABB doorwayBox = new AABB(pos).inflate(0.4, 0.5, 0.4);
            if (!level.getEntities((Entity) null, doorwayBox, e -> e instanceof ServerPlayer || NpcManager.isNpc(e)).isEmpty()) {
                entry.setValue(now + 20L);
                continue;
            }

            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof DoorBlock door) {
                if (door.type().canOpenByHand() && door.isOpen(state)) {
                    door.setOpen(null, level, state, pos, false);
                }
            } else if (state.getBlock() instanceof FenceGateBlock) {
                if (state.getValue(FenceGateBlock.OPEN)) {
                    level.setBlock(pos, state.setValue(FenceGateBlock.OPEN, false), 10);
                    level.playSound(null, pos, SoundEvents.FENCE_GATE_CLOSE, SoundSource.BLOCKS, 1.0F, 1.0F);
                }
            }
            it.remove();
        }
    }
}
