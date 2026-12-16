package com.sighs.universalarmory.portable.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.sighs.universalarmory.armory.ArmoryNetwork;
import com.sighs.universalarmory.portable.*;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.*;
import java.util.function.Predicate;

public final class PortableClient {
    private static final Minecraft MC = Minecraft.getInstance();
    public static final KeyMapping[] KEYS = {key("mode", 88), key("wheel", 258), key("melee", 70), key("throw", 71), key("interact", 69), key("previous", 81)};
    public interface ThemeSaver { void save(int panel, int hud, boolean onChange, boolean nearby, boolean special, boolean gunStatus); }
    public static int panelTheme, hudTheme = 1;
    public static boolean quickHudOnChange = true, quickHudNearbyOnly, showSpecialHud, showGunStatusHud = true;
    public static ThemeSaver saveThemes;
    static CompoundTag view = new CompoundTag();
    static int current, hover = -1;
    static double dx, dy;
    private static LocalPlayer owner;
    private static int sequence, age;
    private static long wheelStart;
    private static double scroll;
    private static boolean held, fired, finishing, accepted;
    private static final InteractionHand MAIN = InteractionHand.MAIN_HAND;

    private PortableClient() { }
    private static KeyMapping key(String id, int code) {
        return new KeyMapping("key.universalarmory." + id, code, "key.categories.universalarmory");
    }
    public static boolean active() { return owner != null && owner == MC.player; }
    static String label(int id) { return KEYS[id].getTranslatedKeyMessage().getString(); }
    static boolean wheel() { return wheelStart != 0 && System.nanoTime() - wheelStart >= 150_000_000L; }
    static boolean ready(int i) { return Loadout.cell(view, i).getBoolean("Ready"); }
    static ItemStack item(int i) { return ItemStack.of(Loadout.cell(view, i).getCompound("Item")); }
    static int[] rows() { return java.util.stream.IntStream.range(0, 9).filter(r -> !Loadout.cell(view, r * 3).isEmpty()).toArray(); }
    private static String quick() { return view.getString("Quick"); }
    private static void cancelWheel() { wheelStart = 0; hover = -1; dx = dy = scroll = 0; }
    public static void reset() {
        if (owner != null) ArmedHand.client(owner, null);
        owner = null;
        view = new CompoundTag();
        held = fired = finishing = accepted = false;
        cancelWheel();
    }
    public static void accept(CompoundTag msg) {
        if (MC.player == null) return;
        if (msg.getBoolean("Exit")) { reset(); return; }
        if (msg.contains("Error")) {
            if (MC.screen instanceof PortableScreen screen) screen.receive(msg);
            else notice(msg.getString("Error"));
            return;
        }
        if (msg.contains("Session")) {
            if (!msg.getString("Session").equals(view.getString("Session"))) { reset(); sequence = 0; }
            if (!msg.getString("Quick").equals(quick())) {
                age = 0;
                fired = finishing = accepted = false;
            }
            owner = MC.player;
            view = msg;
            current = msg.getInt("Current");
            ArmedHand.client(owner, msg);
        } else if (msg.getBoolean("Open")) MC.setScreen(new PortableScreen(msg));
        else if (MC.screen instanceof PortableScreen screen) screen.receive(msg);
    }
    private static void notice(String text) { MC.player.displayClientMessage(Component.literal(text), true); }
    private static void send(String action, int index) {
        var message = new CompoundTag();
        message.putString("Action", action);
        message.putString("Session", view.getString("Session"));
        message.putInt("Index", index);
        message.putInt("Sequence", ++sequence);
        ArmoryNetwork.portable(null, message);
    }
    private static int cycle(int index, int direction) {
        for (int n = 1; n <= 3; n++) {
            int next = index / 3 * 3 + Math.floorMod(index + n * direction, 3);
            if (ready(next)) return next;
        }
        return -1;
    }
    private static int first(int row) {
        int selected = Loadout.preferred(view, row);
        return ready(selected) ? selected : cycle(selected, 1);
    }
    private static void select(int index) {
        if (index < 0 || !ready(index)) notice("槽位不可用");
        else if (index != current) send("select", index);
    }
    public static boolean key(long window, int key, int scan, int action, boolean mouse) {
        if (MC.player == null || window != MC.getWindow().getWindow()) return false;
        if (MC.screen instanceof PortableScreen screen && screen.recording()) {
            if (action == 1) screen.bind(mouse ? InputConstants.Type.MOUSE.getOrCreate(key) : InputConstants.getKey(key, scan));
            return true;
        }
        if (MC.screen != null || !MC.isWindowActive()) return false;
        Predicate<KeyMapping> matches = mapping -> mouse ? mapping.matchesMouse(key) : mapping.matches(key, scan);
        if (matches.test(KEYS[0])) {
            if (!active() && !(MC.player.getOffhandItem().getItem() instanceof PortableItem)
                    && MC.player.getInventory().items.stream().noneMatch(stack -> stack.getItem() instanceof PortableItem)) return false;
            if (action == 1) send(active() ? "exit" : "enter", -1);
            return true;
        }
        if (!active()) return false;
        if (matches.test(KEYS[3]) && action == 0) held = false;
        if (matches.test(KEYS[1])) {
            if (action == 1 && quick().isEmpty()) {
                cancelWheel();
                wheelStart = System.nanoTime();
                MC.options.keyUse.setDown(false);
                MC.options.keyAttack.setDown(false);
            } else if (action == 0) {
                if (wheel() && hover >= 0) select(hover);
                cancelWheel();
            }
            return true;
        }
        if (wheelStart != 0 && !mouse && key == 256) { cancelWheel(); return true; }
        boolean locked = wheelStart != 0 || !quick().isEmpty();
        for (int k = 2; k < KEYS.length; k++) if (matches.test(KEYS[k])) {
            if (!locked && action == 1) switch (k) {
                case 2 -> send("Melee", -1);
                case 3 -> { held = true; send("Throw", -1); }
                case 4 -> interact();
                case 5 -> send("previous", -1);
            }
            return true;
        }
        var o = MC.options;
        for (int row = 0; row < 9; row++) if ((!mouse && key == 49 + row) || matches.test(o.keyHotbarSlots[row])) {
            if (action == 1 && !locked) select(row == current / 3 ? cycle(current, 1) : first(row));
            return true;
        }
        if (locked && (matches.test(o.keyUse) || matches.test(o.keyAttack))) return true;
        return matches.test(o.keyInventory) || matches.test(o.keyDrop) || matches.test(o.keySwapOffhand)
                || matches.test(o.keyPickItem) || matches.test(o.keySaveHotbarActivator) || matches.test(o.keyLoadHotbarActivator);
    }
    private static void interact() {
        if (MC.gameMode == null || MC.hitResult == null || MC.hitResult.getType() == HitResult.Type.MISS) return;
        if (MC.hitResult instanceof BlockHitResult hit) {
            if (owner.level().getBlockState(hit.getBlockPos()).getMenuProvider(owner.level(), hit.getBlockPos()) != null) send("exit", -1);
            MC.gameMode.useItemOn(owner, MAIN, hit);
        } else if (MC.hitResult instanceof EntityHitResult hit) {
            if (!MC.gameMode.interactAt(owner, hit.getEntity(), hit, MAIN).consumesAction()) MC.gameMode.interact(owner, hit.getEntity(), MAIN);
        }
    }
    public static boolean scroll(double delta) {
        if (!active() || MC.screen != null) return false;
        if (!quick().isEmpty()) return true;
        scroll += delta;
        if (Math.abs(scroll) < 1) return true;
        int direction = scroll > 0 ? -1 : 1;
        scroll %= 1;
        if (wheelStart != 0) {
            if (hover >= 0) hover = cycle(hover, direction);
        } else for (int n = 1; n <= 9; n++) {
            int i = first(Math.floorMod(current / 3 + direction * n, 9));
            if (i >= 0) { select(i); break; }
        }
        return true;
    }
    public static boolean pointer(double x, double y) {
        if (!active() || !wheel() || MC.screen != null) return false;
        dx += x; dy += y;
        double length = Math.hypot(dx, dy);
        if (length > 100) { dx *= 100 / length; dy *= 100 / length; }
        int[] rows = rows();
        if (length < 20 || rows.length == 0) hover = -1;
        else {
            double position = Math.atan2(dx, -dy) * rows.length / (2 * Math.PI);
            int row = rows[Math.floorMod((int)Math.round(position), rows.length)];
            if (hover < 0 || hover / 3 != row && Math.abs(position - Math.round(position)) < 0.47) hover = first(row);
        }
        return true;
    }
    public static boolean holdUse() {
        return active() && fired && !finishing && quick().equals("Throw") && owner.isUsingItem();
    }
    public static void tick() {
        if (owner == null) return;
        if (!active() || !owner.isAlive() || MC.gameMode == null) { reset(); return; }
        var virtual = com.sighs.universalarmory.portable.ArmedHand.get(owner);
        if (view.getInt("Slot") < 0 && com.sighs.universalarmory.armory.ArmoryItemIdentity.isSuperbWarfareGun(virtual)) {
            virtual.inventoryTick(owner.level(), owner, owner.getInventory().selected, true);
        }
        if (MC.screen != null || !MC.isWindowActive()) {
            cancelWheel();
            held = false;
            if (!quick().isEmpty()) finish();
            return;
        }
        if (quick().isEmpty() || finishing) return;
        age++;
        var op = IGunOperator.fromLivingEntity(owner);
        ItemStack stack = owner.getMainHandItem();
        boolean gun = IGun.getIGunOrNull(stack) != null;
        if (!fired) {
            if (age < 2 || op.getSynDrawCoolDown() > 0 || owner.isUsingItem()) return;
            if (stack.isEmpty() || owner.getCooldowns().isOnCooldown(stack.getItem())) { finish(); return; }
            fired = true;
            age = 0;
            if (quick().equals("Throw")) {
                var result = MC.gameMode.useItem(owner, MAIN);
                if (result.shouldSwing()) owner.swing(MAIN);
                if (!result.consumesAction()) finish();
            } else if (gun) IClientPlayerGunOperator.fromLocalPlayer(owner).melee();
            else {
                if (MC.hitResult instanceof EntityHitResult target) MC.gameMode.attack(owner, target.getEntity());
                owner.swing(MAIN);
            }
            return;
        }
        if (quick().equals("Throw")) {
            if (owner.isUsingItem() && !held && (stack.useOnRelease() || stack.getUseDuration() > 200)) MC.gameMode.releaseUsingItem(owner);
            if (!owner.isUsingItem() && !owner.swinging) finish();
        } else if (gun) {
            if (op.getSynMeleeCoolDown() > 0) accepted = true;
            else if (accepted || age > 40) finish();
        } else if (!owner.swinging) finish();
    }
    private static void finish() {
        if (!finishing) send("finish", -1);
        finishing = true;
    }
}
