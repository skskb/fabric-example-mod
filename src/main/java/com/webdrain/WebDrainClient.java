package com.webdrain;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

public class WebDrainClient implements ClientModInitializer {

    // --- Water drain tweakables ---
    private static final double MAX_REACH = 4.0;
    private static final int PLAYER_RADIUS = 4;
    private static final int PLAYER_Y_BELOW = 4;
    private static final int PLAYER_Y_ABOVE = 2;
    private static final double MAX_PLAYER_DISTANCE = 12.0;
    private static final double SAFE_RADIUS = 2.0;

    // --- HitWeb tweakables ---
    private static final int HITWEB_SIM_TICKS = 60;          // how far ahead to simulate the flight
    private static final double HITWEB_REACH = 5.2;          // max distance from your eyes to the spot you click
    private static final boolean HITWEB_ENFORCE_REACH = true; // false = always try the exact landing, even if far
    private static final boolean HITWEB_FALLBACK = true;     // web the farthest reachable spot on the flight path
    private static final int HITWEB_GROUND_SCAN = 40;        // how far down to look for the floor
    private static final boolean HITWEB_DEBUG = true;        // action bar messages

    private static boolean enabled = true;
    private static int cooldown = 0;
    private static KeyBinding toggleKey;

    private record Flight(List<Vec3d> path, boolean landed) {}

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.webdrain.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_V,
                KeyBinding.Category.create(Identifier.of("webdrain", "main"))
        ));

        // HitWeb: runs in the same tick as your attack (0 tick delay)
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient() && enabled && WebDrainConfig.INSTANCE.hitWebEnabled
                    && entity instanceof PlayerEntity target && target != player) {
                onHit(MinecraftClient.getInstance(), target);
            }
            return ActionResult.PASS;
        });

        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(MinecraftClient client) {
        while (toggleKey.wasPressed()) {
            enabled = !enabled;
            if (client.player != null) {
                client.player.sendMessage(
                        Text.literal("Auto Web Drain: " + (enabled ? "ON" : "OFF")), true);
            }
        }

        if (!enabled || client.world == null || client.player == null
                || client.interactionManager == null || client.currentScreen != null) {
            return;
        }

        ClientPlayerEntity self = client.player;
        if (findCobwebHotbarSlot(self) == -1) return;

        WebDrainConfig cfg = WebDrainConfig.INSTANCE;

        if (cooldown > 0) { cooldown--; return; }

        Vec3d eye = self.getEyePos();
        List<BlockPos> sources = new ArrayList<>();
        List<BlockPos> flowing = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();

        for (AbstractClientPlayerEntity other : client.world.getPlayers()) {
            if (other == self || other.isSpectator()) continue;
            if (other.squaredDistanceTo(self) > MAX_PLAYER_DISTANCE * MAX_PLAYER_DISTANCE) continue;

            BlockPos base = other.getBlockPos();

            for (int dx = -PLAYER_RADIUS; dx <= PLAYER_RADIUS; dx++) {
                for (int dz = -PLAYER_RADIUS; dz <= PLAYER_RADIUS; dz++) {
                    for (int dy = -PLAYER_Y_BELOW; dy <= PLAYER_Y_ABOVE; dy++) {
                        BlockPos pos = base.add(dx, dy, dz);
                        if (!seen.add(pos)) continue;

                        if (!client.world.getBlockState(pos).isOf(Blocks.WATER)) continue;

                        FluidState fluid = client.world.getFluidState(pos);
                        if (!fluid.isIn(FluidTags.WATER)) continue;

                        Vec3d center = Vec3d.ofCenter(pos);

                        double selfDist = distToPlayer(center, self);
                        if (cfg.safeRadiusEnabled && selfDist <= SAFE_RADIUS) continue;

                        double nearestOther = Double.MAX_VALUE;
                        for (AbstractClientPlayerEntity p : client.world.getPlayers()) {
                            if (p == self || p.isSpectator()) continue;
                            nearestOther = Math.min(nearestOther, distToPlayer(center, p));
                        }
                        if (selfDist <= nearestOther) continue;

                        if (eye.squaredDistanceTo(center) > MAX_REACH * MAX_REACH) continue;

                        if (fluid.isStill()) sources.add(pos);
                        else if (cfg.webFlowingWater) flowing.add(pos);
                    }
                }
            }
        }

        if (sources.isEmpty() && flowing.isEmpty()) return;

        List<BlockPos> targets = new ArrayList<>(sources);
        targets.addAll(flowing);

        int originalSlot = self.getInventory().getSelectedSlot();
        boolean swapped = false;
        int placed = 0;

        for (BlockPos pos : targets) {
            if (placed >= cfg.placementsPerTick) break;

            int webSlot = findCobwebHotbarSlot(self);
            if (webSlot == -1) break;

            if (self.getInventory().getSelectedSlot() != webSlot) {
                self.getInventory().setSelectedSlot(webSlot);
            }
            swapped = true;

            BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
            client.interactionManager.interactBlock(self, Hand.MAIN_HAND, hit);
            placed++;
        }

        if (swapped) {
            self.getInventory().setSelectedSlot(originalSlot);
            client.interactionManager.tick();
            cooldown = cfg.tickDelay;
        }
    }

    // ---------------- HitWeb ----------------

    private static void debug(ClientPlayerEntity self, String msg) {
        if (HITWEB_DEBUG) self.sendMessage(Text.literal("HitWeb: " + msg), true);
    }

    private static boolean placeable(World world, BlockPos pos) {
        BlockState s = world.getBlockState(pos);
        return s.isAir() || s.isOf(Blocks.WATER);
    }

    private static Vec3d topFace(BlockPos ground) {
        return new Vec3d(ground.getX() + 0.5, ground.getY() + 1.0, ground.getZ() + 0.5);
    }

    private static void onHit(MinecraftClient client, PlayerEntity target) {
        ClientPlayerEntity self = client.player;
        World world = client.world;
        if (self == null || world == null || client.interactionManager == null) return;

        // Chance meter (0-100)
        int chance = WebDrainConfig.INSTANCE.hitWebChance;
        if (chance <= 0 || ThreadLocalRandom.current().nextInt(100) >= chance) {
            debug(self, "skipped by chance roll");
            return;
        }

        int webSlot = findCobwebHotbarSlot(self);
        if (webSlot == -1) {
            debug(self, "no cobweb in hotbar");
            return;
        }

        Flight flight = simulate(world, self, target);
        List<Vec3d> path = flight.path();
        if (path.isEmpty()) {
            debug(self, "no flight path");
            return;
        }

        Vec3d eye = self.getEyePos();
        int last = path.size() - 1;
        int stop = HITWEB_FALLBACK ? 0 : last;

        BlockPos chosenGround = null;
        boolean exact = false;
        double chosenDist = 0;
        double landingDist = -1;

        // Start at the predicted landing and walk back along the path until a reachable spot is found
        for (int i = last; i >= stop; i--) {
            BlockPos ground = findGround(world, path.get(i));
            if (ground == null) continue;

            double dist = eye.distanceTo(topFace(ground));
            boolean isLanding = (i == last && flight.landed());
            if (isLanding) landingDist = dist;

            if (!placeable(world, ground.up())) continue;

            if (dist <= HITWEB_REACH) {
                chosenGround = ground;
                chosenDist = dist;
                exact = isLanding;
                break;
            }

            // Reach safeguard off: try the exact landing even if it is far
            if (isLanding && !HITWEB_ENFORCE_REACH) {
                chosenGround = ground;
                chosenDist = dist;
                exact = true;
                break;
            }
        }

        if (chosenGround == null) {
            debug(self, "nothing reachable (landing "
                    + (landingDist < 0 ? "unknown" : String.format("%.1f", landingDist) + " blocks away") + ")");
            return;
        }

        int originalSlot = self.getInventory().getSelectedSlot();
        self.getInventory().setSelectedSlot(webSlot);

        BlockHitResult hit = new BlockHitResult(topFace(chosenGround), Direction.UP, chosenGround, false);
        client.interactionManager.interactBlock(self, Hand.MAIN_HAND, hit);

        self.getInventory().setSelectedSlot(originalSlot);
        client.interactionManager.tick();

        debug(self, (exact ? "placed at landing, " : "placed fallback, ")
                + String.format("%.1f", chosenDist) + " blocks away"
                + (landingDist >= 0 && !exact ? " (landing was " + String.format("%.1f", landingDist) + ")" : ""));
    }

    // Vanilla LivingEntity.takeKnockback: halve old velocity, push away from (dirX, dirZ)
    private static double[] knockback(double[] v, boolean onGround, double dirX, double dirZ, double strength) {
        double len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (len < 1.0E-4) return v;
        double kx = dirX / len * strength;
        double kz = dirZ / len * strength;
        double vy = onGround ? Math.min(0.4, v[1] / 2.0 + strength) : v[1];
        return new double[]{v[0] / 2.0 - kx, vy, v[2] / 2.0 - kz};
    }

    // Simulates the knockback and the flight. Returns every tick's position (feet) and whether it landed.
    private static Flight simulate(World world, ClientPlayerEntity attacker, PlayerEntity target) {
        Vec3d tv = target.getVelocity();
        double[] v = {tv.x, tv.y, tv.z};
        boolean onGround = target.isOnGround();

        // Base knockback: away from the attacker
        v = knockback(v, onGround,
                attacker.getX() - target.getX(), attacker.getZ() - target.getZ(), 0.4);

        // Sprint hit: extra knockback along the direction you are facing
        if (attacker.isSprinting()) {
            double yaw = Math.toRadians(attacker.getYaw());
            v = knockback(v, onGround, Math.sin(yaw), -Math.cos(yaw), 0.5);
        }

        double vx = v[0], vy = v[1], vz = v[2];
        Box box = target.getBoundingBox();
        List<Vec3d> path = new ArrayList<>();

        for (int t = 0; t < HITWEB_SIM_TICKS; t++) {
            Box xb = box.offset(vx, 0, 0);
            if (!world.getBlockCollisions(target, xb).iterator().hasNext()) box = xb; else vx = 0;

            Box zb = box.offset(0, 0, vz);
            if (!world.getBlockCollisions(target, zb).iterator().hasNext()) box = zb; else vz = 0;

            boolean landed = false;
            Box yb = box.offset(0, vy, 0);
            if (!world.getBlockCollisions(target, yb).iterator().hasNext()) {
                box = yb;
            } else if (vy < 0) {
                landed = true;
            } else {
                vy = 0; // bumped head
            }

            path.add(new Vec3d((box.minX + box.maxX) / 2.0, box.minY, (box.minZ + box.maxZ) / 2.0));
            if (landed) return new Flight(path, true);

            vy = (vy - 0.08) * 0.98;
            vx *= 0.91;
            vz *= 0.91;
        }
        return new Flight(path, false);
    }

    // First solid block at or below a point
    private static BlockPos findGround(World world, Vec3d p) {
        BlockPos start = BlockPos.ofFloored(p.x, p.y - 0.01, p.z);
        for (int k = 0; k <= HITWEB_GROUND_SCAN; k++) {
            BlockPos below = start.down(k);
            if (!world.getBlockState(below).getCollisionShape(world, below).isEmpty()) {
                return below;
            }
        }
        return null;
    }

    private static int findCobwebHotbarSlot(ClientPlayerEntity player) {
        for (int i = 0; i < 9; i++) {
            if (player.getInventory().getStack(i).isOf(Items.COBWEB)) return i;
        }
        return -1;
    }

    private static double distToPlayer(Vec3d point, PlayerEntity p) {
        Vec3d feet = new Vec3d(p.getX(), p.getY(), p.getZ());
        return Math.min(point.distanceTo(feet), point.distanceTo(p.getEyePos()));
    }
}
