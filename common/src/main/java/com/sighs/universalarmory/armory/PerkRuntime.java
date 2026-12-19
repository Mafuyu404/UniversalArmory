package com.sighs.universalarmory.armory;

import com.sighs.universalarmory.portable.ArmedHand;
import com.tacz.guns.api.GunProperties;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.*;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import com.tacz.guns.resource.pojo.data.gun.ExtraDamage.DistanceDamagePair;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.LogicalSide;
import org.slf4j.LoggerFactory;

import java.lang.ref.WeakReference;
import java.util.*;

public final class PerkRuntime {
    private PerkRuntime() {}
    public interface BoundBullet {
        Shot ua$shot();
        void ua$impact(Entity target, boolean headshot);
    }
    public interface CollisionView {
        boolean ua$bindCollision(BoundBullet bullet);
    }
    public interface LootContext {
        DamageSource ua$deathSource();
        DamageSource ua$swapSource(DamageSource source);
    }
    static final float WATER_RETENTION = 0.6f;
    public static final class Volley {
        private final Map<Object, net.minecraft.nbt.CompoundTag> counters = new IdentityHashMap<>();

        public void attach(EntityKineticBullet bullet) {
            var shot = shot(bullet);
            if (shot != null) shot.volley = this;
        }

        // Keep paired counter/timer writes from onHit local to the round. Completed buffs stay on the gun.
        private void hit(Object perk, net.minecraft.nbt.CompoundTag tag, Action hit, TaczPerks ctx) throws ReflectiveOperationException {
            var pending = counters.remove(perk);
            if (pending != null) tag.merge(pending);
            var before = tag.copy();
            hit.invoke(ctx);
            for (String key : List.copyOf(tag.getAllKeys())) {
                String timer = key + "Time";
                if (!tag.contains(key, net.minecraft.nbt.Tag.TAG_INT) || !tag.contains(timer, net.minecraft.nbt.Tag.TAG_INT)
                        || tag.getInt(key) != before.getInt(key) + 1 || tag.getInt(timer) <= 0) continue;
                var local = counters.computeIfAbsent(perk, ignored -> new net.minecraft.nbt.CompoundTag());
                local.putInt(key, tag.getInt(key));
                local.putInt(timer, tag.getInt(timer));
                tag.remove(key);
                tag.remove(timer);
            }
        }
    }
    public static final class Shot {
        private Volley volley;
        private float waterRetention = WATER_RETENTION;
        private float gravity = Float.NaN;
        public float gravity(float original) { return Float.isFinite(gravity) ? gravity : original; }
        private boolean headshot;
        public float waterResistance() { return waterRetention == WATER_RETENTION ? 0.4f : 1f - waterRetention; }
        private boolean nativeCollision;
        public boolean trace(EntityKineticBullet bullet) {
            if (!nativeCollision) return false;
            projectile.setPos(bullet.position());
            projectile.setDeltaMovement(bullet.getDeltaMovement());
            projectile.tick();
            if (projectile.isRemoved()) bullet.discard();
            return true;
        }
        private final UUID owner;
        private final WeakReference<ItemStack> stack;
        private final String configuration;
        private final List<net.minecraft.world.effect.MobEffectInstance> effects = new ArrayList<>();
        private Entity projectile;

        private final float armorIgnore;
        private Shot(ServerPlayer player, ItemStack held, float armorIgnore) {
            this.armorIgnore = armorIgnore;
            owner = player.getUUID();
            stack = new WeakReference<>(held);
            configuration = config(held);
        }
    }
    private static Shot shot(Entity bullet) {
        return bullet instanceof BoundBullet bound ? bound.ua$shot() : null;
    }
    private record Session(ServerPlayer player, TaczPerks bridge) {}
    private static final ThreadLocal<Session> ACTIVE = new ThreadLocal<>();
    private static final Map<ServerPlayer, ItemStack> RELOADS = new WeakHashMap<>();
    private static final Set<String> WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static void warn(String name, Throwable failure) {
        if (WARNED.add(name)) LoggerFactory.getLogger(PerkRuntime.class).warn("SBW bridge unavailable: {}", name, failure);
    }
    private static String config(ItemStack stack) {
        var state = stack.getTagElement(TaczPerks.TAG);
        return state == null ? "" : state.getString("Configuration");
    }
    public static Shot bind(EntityKineticBullet bullet, LivingEntity owner, ItemStack stack, float armorIgnore) {
        if (!(owner instanceof ServerPlayer player) || !TaczPerks.enabled() || IGun.getIGunOrNull(stack) == null) return null;
        var held = player.getMainHandItem();
        if (!ItemStack.isSameItemSameTags(stack, held)) return null;
        var shot = new Shot(player, held, armorIgnore);
        if (TaczPerks.installed(held)) run(player, held, "modifyProjectile", ctx -> {
            // Only TaCZ spawns a projectile. The SBW view keeps this round's launch state until impact.
            var type = TaczPerks.sbw("entity.projectile.ProjectileEntity");
            var proxy = (net.minecraft.world.entity.projectile.Projectile) type
                    .getConstructor(net.minecraft.world.level.Level.class).newInstance(bullet.level());
            proxy.setOwner(player);
            proxy.setPos(bullet.position());
            type.getMethod("setZoom", boolean.class).invoke(proxy, IGunOperator.fromLivingEntity(player).getSynIsAiming());
            type.getMethod("setBypassArmorRate", float.class).invoke(proxy, armorIgnore);
            float retention = (float)ctx.property("UNDERWATER_MOTION_SCALE");
            if (Float.isFinite(retention)) type.getMethod("setUnderwaterMotionScale", float.class).invoke(proxy, retention);
            callback(ctx, "modifyProjectile", proxy);
            retention = (float)type.getMethod("getUnderwaterMotionScale").invoke(proxy);
            if (Float.isFinite(retention)) shot.waterRetention = Math.max(0f, Math.min(1f, retention));
            shot.projectile = proxy;
            shot.nativeCollision = ((CollisionView) proxy).ua$bindCollision((BoundBullet) bullet);
            float gravity = (float)ctx.property("GRAVITY");
            if (proxy.isNoGravity()) {
                bullet.setNoGravity(true);
                shot.gravity = 0f;
            } else if (Float.isFinite(gravity) && gravity >= 0 && gravity != ctx.baseGravity) {
                shot.gravity = gravity;
            }
            if (shot.nativeCollision) return;
            // In SBW 0.8.9.2 getEffects() returns an empty default; native hits read this list directly.
            var field = type.getDeclaredField("mobEffects");
            field.setAccessible(true);
            for (Object value : (List<?>) field.get(proxy)) {
                if (value instanceof net.minecraft.world.effect.MobEffectInstance effect) shot.effects.add(effect);
            }
        });
        return shot;
    }
    private static void applyEffects(ServerPlayer player, Entity bullet, LivingEntity victim) {
        var shot = shot(bullet);
        if (shot == null || !shot.owner.equals(player.getUUID())) return;
        for (var effect : shot.effects) victim.addEffect(new net.minecraft.world.effect.MobEffectInstance(effect), player);
    }
    private static ItemStack source(ServerPlayer player, Entity bullet, ResourceLocation id) {
        Shot shot = shot(bullet);
        if (shot == null || !shot.owner.equals(player.getUUID())) return ItemStack.EMPTY;
        var item = shot.stack.get();
        if (item == null || item.isEmpty() || item != player.getMainHandItem() || !shot.configuration.equals(config(item))
                || !id.equals(ArmoryItemIdentity.resourceId(item))) return ItemStack.EMPTY;
        return item;
    }
    @FunctionalInterface private interface Action { void invoke(TaczPerks ctx) throws ReflectiveOperationException; }
    private static void run(ServerPlayer player, ItemStack stack, String operation, Action action) {
        if (stack.isEmpty() || ACTIVE.get() != null) return;
        try {
            var ctx = new TaczPerks(stack);
            ctx.setAiming(stack == player.getMainHandItem() && IGunOperator.fromLivingEntity(player).getSynIsAiming());
            var session = new Session(player, ctx);
            ACTIVE.set(session);
            try {
                new PreviewHand(player, ctx.proxy).render(() -> {
                    try { action.invoke(ctx); }
                    catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
                });
            } finally { ACTIVE.remove(); }
            ctx.save();
            int ammo = ctx.proxy.getOrCreateTagElement("GunData").getInt("Ammo");
            if (ammo >= 0 && ammo <= ctx.capacity && ammo != ctx.gun.getCurrentAmmoCount(stack)
                    && !ctx.gun.useInventoryAmmo(stack)) ctx.gun.setCurrentAmmoCount(stack, ammo);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { warn(operation, failure); }
    }
    public static int reserve(Object data, Entity entity, int amount, boolean consume) {
        var session = ACTIVE.get();
        if (session == null || session.bridge.data != data) return -1;
        if (entity != session.player || amount <= 0) return 0;
        var ctx = session.bridge;
        var player = session.player;
        if (ArmedHand.active(player)) return ArmedHand.ammo(player, amount, consume);
        if (ctx.gun.useDummyAmmo(ctx.real)) {
            int take = Math.min(amount, ctx.gun.getDummyAmmoAmount(ctx.real));
            if (consume) ctx.gun.setDummyAmmoAmount(ctx.real, ctx.gun.getDummyAmmoAmount(ctx.real) - take);
            return take;
        }
        int result = 0;
        for (var item : player.getInventory().items) {
            var ammo = IAmmo.getIAmmoOrNull(item);
            if (ammo == null || !ammo.isAmmoOfGun(ctx.real, item)) continue;
            int take = Math.min(amount - result, item.getCount());
            if (consume) item.shrink(take);
            result += take;
            if (result >= amount) break;
        }
        return result;
    }
    @FunctionalInterface private interface PerkAction {
        void invoke(Object perk, Object instance) throws ReflectiveOperationException;
    }
    private static void eachPerk(TaczPerks ctx, PerkAction action) throws ReflectiveOperationException {
        var type = TaczPerks.sbw("perk.Perk$Type");
        var perks = ctx.data.getClass().getField("perk").get(ctx.data);
        var getter = TaczPerks.sbw("perk.PerkInstance").getMethod("perk");
        for (var key : type.getEnumConstants()) {
            var list = (List<?>)perks.getClass().getMethod("getInstances", type).invoke(perks, key);
            for (Object pick : list) action.invoke(getter.invoke(pick), pick);
        }
    }
    private static void callback(TaczPerks ctx, String method, Entity entity) throws ReflectiveOperationException {
        var instance = TaczPerks.sbw("perk.PerkInstance");
        var action = TaczPerks.sbw("perk.Perk").getMethod(method, ctx.data.getClass(), instance, Entity.class);
        eachPerk(ctx, (perk, pick) -> action.invoke(perk, ctx.data, pick, entity));
    }

    private static final ClassValue<List<java.lang.reflect.Method>> LISTENERS = new ClassValue<>() {
        @Override protected List<java.lang.reflect.Method> computeValue(Class<?> type) {
            return Arrays.stream(type.getMethods()).filter(method -> method.getParameterCount() == 1
                    && method.isAnnotationPresent(SubscribeEvent.class)).toList();
        }
    };
    private static void dispatch(TaczPerks ctx, net.minecraftforge.eventbus.api.Event event) throws ReflectiveOperationException {
        eachPerk(ctx, (perk, pick) -> {
            for (var method : LISTENERS.get(perk.getClass())) {
                if (method.getParameterTypes()[0] == event.getClass()
                        && (!event.isCanceled() || method.getAnnotation(SubscribeEvent.class).receiveCanceled())) {
                    method.invoke(perk, event);
                }
            }
        });
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void chat(net.minecraftforge.event.ServerChatEvent event) {
        var player = event.getPlayer();
        var stack = player.getMainHandItem();
        if (!TaczPerks.installed(stack)) return;
        run(player, stack, "chat", ctx -> dispatch(ctx, event));
        refresh(player, stack);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void loot(net.minecraftforge.event.entity.living.LivingEvent event) {
        DamageSource original;
        if (event instanceof net.minecraftforge.event.entity.living.LivingDropsEvent drops) original = drops.getSource();
        else if (event instanceof net.minecraftforge.event.entity.living.LootingLevelEvent level) original = level.getDamageSource();
        else if (event instanceof net.minecraftforge.event.entity.living.LivingExperienceDropEvent xp)
            original = ((LootContext)xp.getEntity()).ua$deathSource();
        else return;
        if (original == null || !(original.getDirectEntity() instanceof EntityKineticBullet bullet)
                || !(original.getEntity() instanceof ServerPlayer player)) return;
        var stack = source(player, bullet, bullet.getGunId());
        if (!TaczPerks.installed(stack)) return;
        run(player, stack, "loot", ctx -> {
            var damage = source(player, bullet, shot(bullet).headshot);
            if (event instanceof net.minecraftforge.event.entity.living.LivingDropsEvent drops) {
                var view = new net.minecraftforge.event.entity.living.LivingDropsEvent(drops.getEntity(), damage,
                        drops.getDrops(), drops.getLootingLevel(), drops.isRecentlyHit());
                dispatch(ctx, view);
                if (view.isCanceled()) drops.setCanceled(true);
            } else if (event instanceof net.minecraftforge.event.entity.living.LootingLevelEvent level) {
                var view = new net.minecraftforge.event.entity.living.LootingLevelEvent(level.getEntity(), damage, level.getLootingLevel());
                dispatch(ctx, view);
                level.setLootingLevel(view.getLootingLevel());
            } else if (event instanceof net.minecraftforge.event.entity.living.LivingExperienceDropEvent xp
                    && xp.getAttackingPlayer() == player) {
                var victim = (LootContext)xp.getEntity();
                var previous = victim.ua$swapSource(damage);
                try { dispatch(ctx, xp); }
                finally { victim.ua$swapSource(previous); }
            }
        });
    }
    private static void living(String name, Object event) throws ReflectiveOperationException {
        var handler = TaczPerks.sbw("event.LivingEventHandler");
        var method = handler.getDeclaredMethod(name, event.getClass());
        method.setAccessible(true);
        method.invoke(handler.getField("INSTANCE").get(null), event);
    }
    private static DamageSource source(ServerPlayer player, Entity bullet, boolean head) {
        var key = ResourceKey.create(Registries.DAMAGE_TYPE, new ResourceLocation("superbwarfare", head ? "gunfire_headshot" : "gunfire"));
        var shot = shot(bullet);
        Entity direct = bullet;
        if (shot != null && shot.projectile != null) {
            direct = shot.projectile;
            direct.setPos(bullet.position());
            direct.setDeltaMovement(bullet.getDeltaMovement());
        }
        var registry = player.level().registryAccess().registryOrThrow(Registries.DAMAGE_TYPE);
        var normal = registry.getHolderOrThrow(key);
        if (shot == null || shot.armorIgnore <= 0) return new DamageSource(normal, direct, player);
        var piercing = registry.getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE,
                new ResourceLocation("superbwarfare", head ? "gunfire_headshot_absolute" : "gunfire_absolute")));
        if (shot.armorIgnore >= 1) return new DamageSource(piercing, direct, player);
        // TaCZ emits one pre-hit event for both components. Expose both tag sets without counting two hits.
        return new DamageSource(normal, direct, player) {
            @Override public boolean is(net.minecraft.tags.TagKey<net.minecraft.world.damagesource.DamageType> tag) {
                return super.is(tag) || piercing.is(tag);
            }
        };
    }
    private static final ThreadLocal<EntityHurtByGunEvent.Pre> IMPACT = new ThreadLocal<>();

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void heal(net.minecraftforge.event.entity.living.LivingHealEvent event) {
        var impact = IMPACT.get();
        if (impact != null && event.getEntity() == impact.getHurtEntity() && event.getAmount() > 0
                && event.getEntity().isAlliedTo(impact.getAttacker())) impact.setCanceled(true);
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void hurt(EntityHurtByGunEvent.Pre event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || !(event.getAttacker() instanceof ServerPlayer player)
                || !(event.getHurtEntity() instanceof LivingEntity victim)) return;
        var stack = source(player, event.getBullet(), event.getGunId());
        run(player, stack, "hurt", ctx -> {
            var shot = shot(event.getBullet());
            shot.headshot = event.isHeadShot();
            var type = TaczPerks.sbw("perk.Perk");
            var onHit = type.getMethod("onHit", LivingEntity.class, ctx.data.getClass(),
                    TaczPerks.sbw("perk.PerkInstance"), Entity.class);
            eachPerk(ctx, (perk, pick) -> {
                if (shot.volley == null) {
                    onHit.invoke(perk, player, ctx.data, pick, victim);
                    return;
                }
                var perks = ctx.data.getClass().getField("perk").get(ctx.data);
                var tag = (net.minecraft.nbt.CompoundTag)perks.getClass().getMethod("getTag", type).invoke(perks, perk);
                if (tag != null) shot.volley.hit(perk, tag, data -> onHit.invoke(perk, player, data.data, pick, victim), ctx);
            });
            var hurt = new LivingHurtEvent(victim, source(player, event.getBullet(), event.isHeadShot()), event.getBaseAmount());
            IMPACT.set(event);
            try { living("handleGunPerksWhenHurt", hurt); }
            finally { IMPACT.remove(); }
            if (!event.isCanceled() && Float.isFinite(hurt.getAmount()) && hurt.getAmount() >= 0) event.setBaseAmount(hurt.getAmount());
        });
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void hit(EntityHurtByGunEvent.Post event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || !(event.getAttacker() instanceof ServerPlayer player)
                || !(event.getHurtEntity() instanceof LivingEntity victim)) return;
        var stack = source(player, event.getBullet(), event.getGunId());
        applyEffects(player, event.getBullet(), victim);
        run(player, stack, "experience", ctx -> {
            var hurt = new LivingHurtEvent(victim, source(player, event.getBullet(), event.isHeadShot()), event.getAmount());
            living("giveExpToWeapon", hurt);
            living("handleGunLevels", hurt);
        });
    }
    @SubscribeEvent public static void kill(EntityKillByGunEvent event) {
        if (event.getLogicalSide() != LogicalSide.SERVER || !(event.getAttacker() instanceof ServerPlayer player)) return;
        var stack = source(player, event.getBullet(), event.getGunId());
        run(player, stack, "kill", ctx -> {
            var death = new LivingDeathEvent(event.getKilledEntity(), source(player, event.getBullet(), event.isHeadShot()));
            var hurt = new LivingHurtEvent(event.getKilledEntity(), death.getSource(), event.getBaseDamage());
            living("giveExpToWeapon", hurt);
            living("handleGunLevels", hurt);
            living("handleGunPerksWhenDeath", death);
            living("giveKillExpToWeapon", death);
        });
    }
    public static float thermal(ItemStack stack, float original, boolean cooling) {
        var feed = feed(stack);
        if (feed == null) return original;
        float result = cooling ? feed.cooling : feed.heat;
        return Float.isFinite(result) && result >= 0 ? result : original;
    }
    private record Feed(ResourceLocation id, int ammo, net.minecraft.nbt.CompoundTag perks, boolean direct,
                        float heat, float cooling, PerkRules.Policy policy) {}
    private static final ThreadLocal<Map<ItemStack, Feed>> FEEDS = ThreadLocal.withInitial(WeakHashMap::new);

    private static Feed feed(ItemStack stack) {
        if (!TaczPerks.installed(stack)) return null;
        var gun = IGun.getIGunOrNull(stack);
        var id = gun.getGunId(stack);
        int ammo = gun.getCurrentAmmoCount(stack);
        var perks = stack.getTagElement(TaczPerks.TAG).getCompound("Perks");
        var cache = FEEDS.get();
        var previous = cache.get(stack);
        if (previous != null && previous.policy == PerkRules.current() && previous.id.equals(id)
                && previous.ammo == ammo && previous.perks.equals(perks)) return previous;
        try {
            var ctx = new TaczPerks(stack);
            var result = new Feed(id, ammo, perks.copy(), ctx.capacity > 0 && ctx.property("MAGAZINE") == 0,
                    ctx.model.hasHeatData() ? (float)ctx.property("HEAT_PER_SHOOT") : Float.NaN,
                    ctx.model.hasHeatData() ? (float)ctx.property("NATURAL_COOLDOWN") : Float.NaN, PerkRules.current());
            cache.put(stack, result);
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            warn("feed", failure);
            return null;
        }
    }
    public static boolean inventoryFeed(ItemStack stack) {
        var feed = feed(stack);
        return feed != null && feed.direct;
    }
    public static void afterShot(LivingEntity shooter, ItemStack stack) {
        if (!(shooter instanceof ServerPlayer player) || !TaczPerks.installed(stack)) return;
        run(player, stack, "afterShot", ctx -> {
            var progress = ctx.proxy.getOrCreateTagElement("GunData");
            double increment = ctx.model.hasHeatData() ? 0 : ctx.property("HEAT_PER_SHOOT");
            if (increment > 0 && Double.isFinite(increment)) {
                double heat = progress.getDouble("Heat") + increment;
                progress.putDouble("Heat", heat);
                if (heat >= 100) progress.putBoolean("OverHeat", true);
            }
            int current = progress.getInt("CustomRPM");
            var modifier = TaczPerks.sbw("perk.Perk").getMethod("getModifiedCustomRPM", int.class,
                    ctx.data.getClass(), TaczPerks.sbw("perk.PerkInstance"));
            int[] next = {current};
            eachPerk(ctx, (perk, pick) -> next[0] = (int)modifier.invoke(perk, next[0], ctx.data, pick));
            if (next[0] > 0) {
                progress.putInt("CustomRPM", next[0]);
                progress.putLong("LastShot", player.level().getGameTime());
            }
        });
    }
    public static int speedBonus(ItemStack stack) {
        var state = stack.getTagElement(TaczPerks.TAG);
        return state == null || !TaczPerks.installed(stack) ? 0 : state.getCompound("GunData").getInt("CustomRPM");
    }
    static void resetSpeed(ItemStack stack) {
        var state = stack.getTagElement(TaczPerks.TAG);
        if (state == null) return;
        var progress = state.getCompound("GunData");
        progress.remove("LastShot");
        progress.remove("CustomRPM");
    }
    private static boolean locked(ItemStack stack) {
        return TaczPerks.installed(stack) && stack.getTagElement(TaczPerks.TAG).getCompound("GunData").getBoolean("OverHeat");
    }
    @SubscribeEvent public static void checkHeat(GunShootEvent event) {
        if (locked(event.getGunItemStack())) event.setCanceled(true);
    }
    private record Inputs(ItemStack stack, int ammo, int speed, net.minecraft.nbt.CompoundTag state) {}
    private static final ThreadLocal<Map<LivingEntity, Inputs>> INPUTS = ThreadLocal.withInitial(WeakHashMap::new);

    // Rebuild from TaCZ's base cache, never multiply an already modified cache.
    private static void refresh(LivingEntity player, ItemStack stack) {
        var inputs = INPUTS.get();
        if (!TaczPerks.installed(stack)) {
            if (inputs.remove(player) != null && IGun.getIGunOrNull(stack) != null)
                AttachmentPropertyManager.postChangeEvent(player, stack);
            return;
        }
        var previous = inputs.get(player);
        int ammo = IGun.getIGunOrNull(stack).getCurrentAmmoCount(stack);
        int speed = speedBonus(stack);
        var state = stack.getTagElement(TaczPerks.TAG).getCompound("Perks");
        if (previous != null && previous.stack == stack && previous.ammo == ammo && previous.speed == speed && previous.state.equals(state)) return;
        inputs.put(player, new Inputs(stack, ammo, speed, state.copy()));
        AttachmentPropertyManager.postChangeEvent(player, stack);
    }
    @SubscribeEvent public static void fire(GunFireEvent event) {
        var player = event.getShooter();
        if (locked(event.getGunItemStack())) event.setCanceled(true);
        else if (player instanceof ServerPlayer) refresh(player, player.getMainHandItem());
    }
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var stack = event.player.getMainHandItem();
        if (!(event.player instanceof ServerPlayer player)) {
            if (event.player.isLocalPlayer()) refresh(event.player, stack);
            return;
        }
        if (!TaczPerks.installed(stack)) {
            RELOADS.remove(player);
            refresh(player, stack);
            return;
        }
        var state = IGunOperator.fromLivingEntity(player).getSynReloadState().getStateType();
        var previous = RELOADS.get(player);
        if (speedBonus(stack) > 0) {
            long elapsed = player.level().getGameTime() - stack.getTagElement(TaczPerks.TAG).getCompound("GunData").getLong("LastShot");
            if (state.isReloading() || elapsed < 0 || elapsed >= 20) resetSpeed(stack);
        }
        boolean start = state.isReloading() && previous != stack;
        boolean finish = state.isReloadFinishing() && previous == stack;
        if (!state.isReloading()) RELOADS.remove(player);
        else if (finish) RELOADS.put(player, ItemStack.EMPTY);
        else if (start && previous != ItemStack.EMPTY) RELOADS.put(player, stack);
        run(player, stack, "tick", ctx -> {
            if (start && previous != ItemStack.EMPTY) callback(ctx, "preReload", player);
            if (finish) callback(ctx, "postReload", player);
            var handler = TaczPerks.sbw("event.GunEventHandler");
            var instance = handler.getField("INSTANCE").get(null);
            if (ctx.proxy.getOrCreateTagElement("GunData").getDouble("Heat") > 0) {
                handler.getMethod("handleCooldown", Entity.class, ctx.data.getClass()).invoke(instance, player, ctx.data);
            }
            handler.getMethod("tickPerk", Entity.class, ctx.data.getClass()).invoke(instance, player, ctx.data);
        });
        refresh(player, stack);
    }
    @SubscribeEvent public static void draw(GunDrawEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var current = event.getCurrentGunItem();
        var previous = event.getPreviousGunItem();
        if (previous != null && previous != current) resetSpeed(previous);
        if (current != null && current != previous && TaczPerks.installed(current)) {
            resetSpeed(current);
            run(player, current, "draw", ctx -> callback(ctx, "onChangeSlot", player));
            refresh(player, current);
        }
        RELOADS.remove(player);
    }

    private record MeleeTarget(ServerPlayer player, LivingEntity victim, ItemStack weapon) {}
    private static final ThreadLocal<MeleeTarget> MELEE = new ThreadLocal<>();

    public static void withMeleeTarget(LivingEntity shooter, LivingEntity victim, Runnable attack) {
        if (!(shooter instanceof ServerPlayer player) || !TaczPerks.installed(player.getMainHandItem())) {
            attack.run();
            return;
        }
        var previous = MELEE.get();
        MELEE.set(new MeleeTarget(player, victim, player.getMainHandItem()));
        try { attack.run(); }
        finally {
            if (previous == null) MELEE.remove();
            else MELEE.set(previous);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void meleeHit(LivingHurtEvent event) {
        var target = MELEE.get();
        if (target == null || target.victim != event.getEntity() || target.player != event.getSource().getDirectEntity()
                || !event.getSource().is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK)
                || target.weapon != target.player.getMainHandItem() || event.getAmount() <= 0) return;
        MELEE.remove();
        run(target.player, target.weapon, "meleeHit", ctx -> {
            var plain = target.weapon.copy();
            plain.getTagElement(TaczPerks.TAG).remove("Perks");
            double multiplier = ratio(ctx, new TaczPerks(plain), "MELEE_DAMAGE");
            float amount = (float)(event.getAmount() * multiplier);
            if (Float.isFinite(amount)) event.setAmount(amount);
            living("handleGunPerksWhenHurt", event);
        });
    }
    @SubscribeEvent public static void melee(GunMeleeEvent event) {
        if (event.getShooter() instanceof ServerPlayer player && TaczPerks.installed(event.getGunItemStack()))
            run(player, event.getGunItemStack(), "melee", ctx -> callback(ctx, "onMeleeSwing", player));
    }
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void attributes(AttachmentPropertyEvent event) { modify(event.getGunItem(), event.getCacheProperty()); }
    public static void modify(ItemStack stack, AttachmentCacheProperty cache) {
        if (!TaczPerks.installed(stack)) return;
        try {
            var explosion = cache.getCache(GunProperties.EXPLOSION);
            var headshot = cache.getCache(GunProperties.HEADSHOT_MULTIPLIER);
            var ctx = new TaczPerks(stack, explosion, headshot);
            var plain = stack.copy();
            plain.getTagElement(TaczPerks.TAG).remove("Perks");
            var base = new TaczPerks(plain, explosion, headshot);
            float power = (float) ctx.property("EXPLOSION_DAMAGE");
            float radius = (float) ctx.property("EXPLOSION_RADIUS");
            if (Float.isFinite(power) && Float.isFinite(radius) &&
                    (power != (float) base.property("EXPLOSION_DAMAGE") || radius != (float) base.property("EXPLOSION_RADIUS"))) {
                boolean existing = explosion != null && explosion.isExplode();
                cache.setCache(GunProperties.EXPLOSION, new com.tacz.guns.resource.pojo.data.gun.ExplosionData(
                        power > 0 && radius > 0, radius, power, existing && explosion.isKnockback(),
                        existing ? explosion.getDelay() : -1, existing && explosion.isDestroyBlock()));
            }
            double factor = ratio(ctx, base, "DAMAGE");
            var damage = cache.getCache(GunProperties.DAMAGE);
            if (damage != null && factor != 1) {
                var updated = new LinkedList<DistanceDamagePair>();
                for (var pair : damage) updated.add(new DistanceDamagePair(pair.getDistance(), (float)(pair.getDamage() * factor)));
                cache.setCache(GunProperties.DAMAGE, updated);
            }
            var speed = cache.getCache(GunProperties.AMMO_SPEED);
            if (speed != null) cache.setCache(GunProperties.AMMO_SPEED, (float)(speed * ratio(ctx, base, "VELOCITY")));
            var armor = cache.getCache(GunProperties.ARMOR_IGNORE);
            if (armor != null) cache.setCache(GunProperties.ARMOR_IGNORE, (float)Math.max(0, Math.min(1, armor + ctx.property("BYPASSES_ARMOR") - base.property("BYPASSES_ARMOR"))));
            var rpm = cache.getCache(GunProperties.ROUNDS_PER_MINUTE);
            if (rpm != null) {
                int rate = (int)Math.round(rpm * ratio(ctx, base, "RPM"));
                int bonus = speedBonus(stack);
                if (!ctx.heatDrivenRate && bonus > 0) rate = Math.min(1200, rate + bonus);
                cache.setCache(GunProperties.ROUNDS_PER_MINUTE, rate);
            }
            if (headshot != null) {
                float result = (float)(headshot + ctx.property("HEADSHOT") - base.property("HEADSHOT"));
                if (Float.isFinite(result)) cache.setCache(GunProperties.HEADSHOT_MULTIPLIER, Math.max(0, result));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) { warn("properties", failure); }
    }
    private static double ratio(TaczPerks ctx, TaczPerks base, String key) throws ReflectiveOperationException {
        double original = base.property(key), result = ctx.property(key);
        return original > 0 && Double.isFinite(result) && result >= 0 ? result / original : 1;
    }
}
