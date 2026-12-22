package sfmod.etbw2_core.curios.event;

import sfmod.etbw2_core.curios.Etbw2Curios;
import sfmod.etbw2_core.curios.config.Etbw2Config;
import sfmod.etbw2_core.curios.init.ModItems;
import sfmod.etbw2_core.curios.item.NightmareAmuletItem;
import sfmod.etbw2_core.curios.item.ShadowAmuletItem;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import net.minecraftforge.registries.ForgeRegistries;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.*;

public class CuriosEventHandler {

    // ==================== Nightmare Amulet: Track nightmare stalker hits ====================

    /** Maps player UUID -> game tick when last hit by nightmare_stalker */
    private static final Map<UUID, Long> NIGHTMARE_HIT_TIMESTAMPS = new HashMap<>();

    /** How long after being hit we should block nightmare effects (ticks) */
    private static final long NIGHTMARE_EFFECT_WINDOW = 40L; // 2 seconds

    /** Blocked effect IDs when hit by nightmare stalker */
    private static final List<ResourceLocation> BLOCKED_EFFECTS = List.of(
            new ResourceLocation("minecraft", "blindness"),
            new ResourceLocation("minecraft", "wither"),
            new ResourceLocation("born_in_chaos_v1", "gaze_of_terror"),
            new ResourceLocation("born_in_chaos_v1", "magic_depletion")
    );

    // ==================== Shadow Amulet: Dimension + Effect management ====================

    /** Tick counter for durability drain (every 5 seconds = 100 ticks) */
    private static final int DRAIN_INTERVAL = 100;

    /** Effects per level tier */
    private static final List<List<EffectDef>> EFFECTS_BY_TIER = List.of(
            // Tier 0 (unused, index by level-1)
            List.of(),
            // Level 1-2
            List.of(
                    new EffectDef(MobEffects.DAMAGE_RESISTANCE, 0, false), // Resistance I
                    new EffectDef(MobEffects.DAMAGE_BOOST, 0, false)       // Strength I
            ),
            // Level 3-4
            List.of(
                    new EffectDef(MobEffects.DAMAGE_RESISTANCE, 1, false), // Resistance II
                    new EffectDef(MobEffects.DAMAGE_BOOST, 1, false),      // Strength II
                    new EffectDef(MobEffects.REGENERATION, 1, false)       // Regeneration II (lv4+)
            ),
            // Level 5
            List.of(
                    new EffectDef(MobEffects.DAMAGE_RESISTANCE, 3, false), // Resistance IV
                    new EffectDef(MobEffects.DAMAGE_BOOST, 2, false),      // Strength III
                    new EffectDef(MobEffects.REGENERATION, 1, false),      // Regeneration II (lv5)
                    new EffectDef(MobEffects.MOVEMENT_SPEED, 0, false)     // Speed I
            )
    );

    /** Shadowlands dimension IDs */
    private static final List<ResourceLocation> SHADOWLANDS_DIMENSIONS = List.of(
            new ResourceLocation("shadowlands", "shadow_forest"),
            new ResourceLocation("shadowlands", "blood_forest"),
            new ResourceLocation("shadowlands", "vellium"),
            new ResourceLocation("shadowlands", "glowshroom_forest")
    );

    // ==================== Anvil Events ====================

    @SubscribeEvent
    public void onAnvilUpdate(AnvilUpdateEvent event) {
        ItemStack left = event.getLeft();
        ItemStack right = event.getRight();

        // Shadow Amulet material interactions
        if (left.getItem() instanceof ShadowAmuletItem) {
            var rightKey = ForgeRegistries.ITEMS.getKey(right.getItem());
            if (rightKey == null) return;

            int level = ShadowAmuletItem.getLevel(left);

            // Resolve upgrade item from config (empty = auto-detect)
            ResourceLocation upgradeId = resolveConfigItem(Etbw2Config.COMMON.shadowAmuletUpgradeItem.get(),
                    "etbw2", "shadow_crystal", "minecraft", "ender_eye");
            // Resolve repair item from config (empty = auto-detect)
            ResourceLocation repairId = resolveConfigItem(Etbw2Config.COMMON.shadowAmuletRepairItem.get(),
                    "etbw2", "shadow_essence", "minecraft", "quartz");

            // Upgrade: configured item (level < 5)
            if (rightKey.equals(upgradeId) && level < 5) {
                ItemStack output = left.copy();
                ShadowAmuletItem.upgrade(output);
                event.setOutput(output);
                event.setCost(ShadowAmuletItem.getUpgradeXpCost(level));
                event.setMaterialCost(1);
            }
            // Repair: configured item (any level, when damaged)
            else if (rightKey.equals(repairId) && left.isDamaged()) {
                ItemStack output = left.copy();
                ShadowAmuletItem.healDurability(output, ShadowAmuletItem.getRepairAmount());
                event.setOutput(output);
                event.setCost(Etbw2Config.COMMON.shadowAmuletRepairXpCost.get());
                event.setMaterialCost(1);
            }
        }
    }

    // ==================== Tick Events ====================

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.side != LogicalSide.SERVER) return;

        Player player = event.player;
        UUID uuid = player.getUUID();
        long gameTime = player.level().getGameTime();

        // Check for Shadow Amulet
        ItemStack shadowAmulet = findBrightOrnament(player, ModItems.SHADOW_AMULET.get());
        if (!shadowAmulet.isEmpty() && shadowAmulet.getItem() instanceof ShadowAmuletItem) {
            ResourceLocation dimId = player.level().dimension().location();
            boolean effective = isEffectiveDimension(dimId);
            int level = ShadowAmuletItem.getLevel(shadowAmulet);
            int maxDur = ShadowAmuletItem.getMaxDurabilityForLevel(level);
            int currentDur = maxDur - shadowAmulet.getDamageValue();

            // Debug log every 5 seconds
            if (gameTime % 100 == 0) {
                Etbw2Curios.LOGGER.info("[ShadowAmulet] Player={}, Dim={}, Effective={}, Level={}, Durability={}/{}, DamageValue={}",
                        player.getName().getString(), dimId, effective, level, currentDur, maxDur, shadowAmulet.getDamageValue());
            }

            handleShadowAmuletTick(player, shadowAmulet, gameTime);
        }

        // Check for Nightmare Amulet effect cleaning
        if (Etbw2Curios.BORN_IN_CHAOS_LOADED && ModItems.NIGHTMARE_AMULET != null) {
            ItemStack nightmareAmulet = findBrightOrnament(player, ModItems.NIGHTMARE_AMULET.get());
            if (!nightmareAmulet.isEmpty()) {
                handleNightmareAmuletTick(player, uuid, gameTime);
            }
        }
    }

    /**
     * Shadow Amulet tick: apply effects in effective dimensions, drain durability.
     */
    private void handleShadowAmuletTick(Player player, ItemStack stack, long gameTime) {
        ResourceLocation dimensionId = player.level().dimension().location();

        if (!isEffectiveDimension(dimensionId)) {
            return; // Not in effective dimension, no effects
        }

        int level = ShadowAmuletItem.getLevel(stack);
        int maxDurability = ShadowAmuletItem.getMaxDurabilityForLevel(level);
        int currentDurability = maxDurability - stack.getDamageValue();

        // Durability drain: 1 point every 5 seconds (100 ticks)
        if (gameTime % DRAIN_INTERVAL == 0 && currentDurability > 0) {
            stack.setDamageValue(stack.getDamageValue() + 1);
            currentDurability--; // Update local tracking
        }

        // Apply tiered effects only if durability > 0
        if (currentDurability > 0) {
            int tierIndex = getTierIndex(level);
            if (tierIndex > 0 && tierIndex < EFFECTS_BY_TIER.size()) {
                for (EffectDef def : EFFECTS_BY_TIER.get(tierIndex)) {
                    // Level 3: override regeneration to amplifier 0 (Regen I)
                    int amplifier = def.amplifier();
                    if (level == 3 && def.effect() == MobEffects.REGENERATION) {
                        amplifier = 0;
                    }
                    // Refresh when remaining duration <= 4 seconds (80 ticks)
                    MobEffectInstance existing = player.getEffect(def.effect());
                    if (existing == null || existing.getDuration() <= 80) {
                        player.addEffect(new MobEffectInstance(
                                def.effect(),
                                200, // 10 seconds, refreshed at 4 second threshold
                                amplifier,
                                def.ambient(),
                                true,  // visible
                                true   // show icon
                        ));
                    }
                }
            }
        }
    }

    /**
     * Nightmare Amulet tick: remove blocked effects if recently hit by nightmare stalker.
     */
    private void handleNightmareAmuletTick(Player player, UUID uuid, long gameTime) {
        Long lastHit = NIGHTMARE_HIT_TIMESTAMPS.get(uuid);
        if (lastHit == null) return;

        if (gameTime - lastHit <= NIGHTMARE_EFFECT_WINDOW) {
            // Remove blocked effects
            for (ResourceLocation effectId : BLOCKED_EFFECTS) {
                var effect = ForgeRegistries.MOB_EFFECTS.getValue(effectId);
                if (effect != null && player.hasEffect(effect)) {
                    player.removeEffect(effect);
                }
            }
        } else {
            // Window expired, clean up
            NIGHTMARE_HIT_TIMESTAMPS.remove(uuid);
        }
    }

    // ==================== Hurt Events ====================

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onLivingHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        DamageSource source = event.getSource();

        // --- Nightmare Amulet: track nightmare stalker hits ---
        if (Etbw2Curios.BORN_IN_CHAOS_LOADED && source.getEntity() != null) {
            ResourceLocation attackerId = ForgeRegistries.ENTITY_TYPES.getKey(source.getEntity().getType());
            if (attackerId != null && attackerId.equals(new ResourceLocation("born_in_chaos_v1", "nightmare_stalker"))) {
                ItemStack amulet = findBrightOrnament(player, ModItems.NIGHTMARE_AMULET.get());
                if (!amulet.isEmpty()) {
                    NIGHTMARE_HIT_TIMESTAMPS.put(player.getUUID(), player.level().getGameTime());
                }
            }
        }

        // --- Shadow Amulet: immune to shadow_damnation ---
        ItemStack shadowAmulet = findBrightOrnament(player, ModItems.SHADOW_AMULET.get());
        if (!shadowAmulet.isEmpty()) {
            // Check for etbw2:shadow_damnation damage by message ID
            String msgId = source.getMsgId();
            if ("etbw2.shadow_damnation".equals(msgId) || "shadow_damnation".equals(msgId)) {
                event.setAmount(0);
                event.setCanceled(true);
            }
        }
    }

    // ==================== Helper Methods ====================

    /**
     * Find an equipped item in the bright_ornaments curios slot.
     */
    private static ItemStack findBrightOrnament(Player player, Item targetItem) {
        if (player instanceof ServerPlayer serverPlayer) {
            var lazyHandler = CuriosApi.getCuriosInventory(serverPlayer);
            var resolved = lazyHandler.resolve();
            if (resolved.isPresent()) {
                var inventory = resolved.get();
                var slotsHandler = inventory.getStacksHandler("shadow_curios");
                if (slotsHandler.isPresent()) {
                    var stacks = slotsHandler.get().getStacks();
                    for (int i = 0; i < stacks.getSlots(); i++) {
                        ItemStack stack = stacks.getStackInSlot(i);
                        if (stack.is(targetItem)) {
                            return stack;
                        }
                    }
                }
            }
        }
        return ItemStack.EMPTY;
    }

    /**
     * Check if the given dimension is an effective dimension for the shadow amulet.
     * If Shadowlands is installed, effective dimensions are shadowlands dimensions.
     * Otherwise, only the End is effective.
     */
    private static boolean isEffectiveDimension(ResourceLocation dimensionId) {
        if (Etbw2Curios.SHADOWLANDS_LOADED) {
            return SHADOWLANDS_DIMENSIONS.contains(dimensionId);
        }
        return dimensionId.equals(new ResourceLocation("minecraft", "the_end"));
    }

    /**
     * Get the tier index for effects based on amulet level.
     * Level 1-2 → index 1, Level 3-4 → index 2, Level 5 → index 3
     */
    private static int getTierIndex(int level) {
        if (level <= 2) return 1;
        if (level <= 4) return 2;
        return 3;
    }

    /**
     * Resolve a configured item ID. Falls back to default if the item exists in the registry,
     * otherwise falls back to fallback. Player config always overrides.
     */
    private static ResourceLocation resolveConfigItem(String configValue, String defaultNamespace, String defaultPath, String fallbackNamespace, String fallbackPath) {
        if (configValue != null && !configValue.isEmpty()) {
            String[] parts = configValue.split(":");
            if (parts.length == 2) {
                return new ResourceLocation(parts[0], parts[1]);
            }
            Etbw2Curios.LOGGER.warn("Invalid config item format: '{}', expected 'modid:item_id'. Using default/fallback.", configValue);
        }

        Item defaultItem = ForgeRegistries.ITEMS.getValue(new ResourceLocation(defaultNamespace, defaultPath));
        if (defaultItem != null && defaultItem != Items.AIR) {
            return new ResourceLocation(defaultNamespace, defaultPath);
        }

        return new ResourceLocation(fallbackNamespace, fallbackPath);
    }

    /**
     * Simple effect definition holder.
     */
    private record EffectDef(net.minecraft.world.effect.MobEffect effect, int amplifier, boolean ambient) {}
}
