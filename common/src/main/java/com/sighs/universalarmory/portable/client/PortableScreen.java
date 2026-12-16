package com.sighs.universalarmory.portable.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.screen.ApricityScreen;
import com.sighs.universalarmory.armory.ArmoryNetwork;
import com.sighs.universalarmory.portable.Loadout;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import static com.sighs.universalarmory.portable.client.PortableClient.*;

public final class PortableScreen extends ApricityScreen {
    enum Page { KIT, STORE, DETAIL, OPTIONS }
    final Minecraft mc = Minecraft.getInstance();
    final InputConstants.Key[] keys = new InputConstants.Key[KEYS.length];
    final Map<String, Double> offsets = new HashMap<>();
    final Map<String, Element> scrollers = new HashMap<>();
    CompoundTag state;
    Page page = Page.KIT, origin = Page.KIT;
    int theme = panelTheme, hud = hudTheme, auto, capture = -1;
    int selected, move = -1, drag = -1, number, candidate = -1;
    boolean bag, sort, choosing, hudOnChange, hudNearby, hudSpecial, hudGunStatus;
    String filter = "GUN", search = "", focus = "", slot = "", sources = "", hint = "", query = "";
    net.minecraft.world.item.ItemStack perkDraft;
    CompoundTag draftState;
    String question;
    Runnable confirmation;
    private Document doc;
    private long generation = -1;
    private int sequence, viewport;
    private String pending = "";
    private boolean redraw = true, restoring;

    public PortableScreen(CompoundTag initial) {
        super("portable/loadout.html");
        state = initial;
        restoreOptions();
        if (initial.contains("Target")) ask("改绑至 " + initial.getString("Target").substring(0, 8) + "？原库引用将不可用。", () -> send("bind"));
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void removed() {
        if (mc.getConnection() != null) send("close");
        super.removed();
    }
    @Override public void onClose() {
        if (confirmation != null) confirmation = null;
        else if (page == Page.DETAIL) navigate(origin);
        else if (page == Page.KIT && move >= 0) move = -1;
        else super.onClose();
        redraw = true;
    }
    @Override public void tick() {
        super.tick();
        Document active = getLinkedDocument();
        if (active == null) return;
        int width = (int)active.getViewportSize().width();
        if (active != doc || generation != active.getRefreshGeneration() || viewport != width) {
            doc = active;
            generation = doc.getRefreshGeneration();
            viewport = width;
            scrollers.clear();
            redraw = true;
        }
        if (restoring) {
            scrollers.forEach((key, element) -> element.setScrollTop(offsets.getOrDefault(key, 0d)));
            restoring = false;
        }
        if (!redraw || doc.getElementById("desk") == null) return;
        scrollers.forEach((key, element) -> offsets.put(key, (double)element.getScrollTop()));
        scrollers.clear();
        redraw = false;
        Document.runWithContext(doc, () -> {
            Desk layout = switch (theme) {
                case 1 -> new MatrixDesk(doc, this);
                case 2 -> new SignalDesk(doc, this);
                default -> new StudioDesk(doc, this);
            };
            layout.render();
        });
        restoring = true;
    }
    void act(Runnable action) {
        if (!pending.isEmpty()) return;
        hint = "";
        try { action.run(); }
        catch (IllegalArgumentException ex) { hint = Objects.toString(ex.getMessage(), "无法完成操作"); }
        redraw = true;
    }
    void ask(String prompt, Runnable yes) { question = prompt; confirmation = yes; }
    boolean recording() { return capture > 0; }
    void bind(InputConstants.Key key) {
        if (key.getValue() != 256) {
            boolean conflict = key.getType() == InputConstants.Type.KEYSYM && key.getValue() >= 49 && key.getValue() <= 57;
            for (int i = 0; i < keys.length; i++) if (i != capture && keys[i].equals(key)) conflict = true;
            if (conflict || key.equals(InputConstants.UNKNOWN)) hint = "按键已占用";
            else { keys[capture] = key; hint = "应用后生效"; }
        }
        capture = -1;
        redraw = true;
    }
    void restoreOptions() {
        theme = panelTheme; hud = hudTheme; auto = state.getInt("Auto");
        hudOnChange = quickHudOnChange; hudNearby = quickHudNearbyOnly; hudSpecial = showSpecialHud; hudGunStatus = showGunStatusHud;
        for (int i = 0; i < keys.length; i++) keys[i] = KEYS[i].getKey();
    }
    void navigate(Page next) {
        if (page == Page.OPTIONS) restoreOptions();
        if (page != Page.DETAIL || origin != next) {
            number = 0; bag = false; filter = next == Page.KIT ? "GUN" : ""; search = "";
            choosing = false;
        }
        page = next;
        focus = sources = slot = query = "";
        move = candidate = -1;
        send("page");
    }
    void detail(String id) {
        origin = page;
        page = Page.DETAIL;
        focus = id;
        send("page");
    }
    void send(String action) { send(action, request -> {}); }
    void send(String action, Consumer<CompoundTag> configure) {
        if (!pending.isEmpty() && !action.equals("close")) return;
        var packet = new CompoundTag();
        packet.putString("Token", state.getString("Token"));
        packet.putString("Target", state.getString("Target"));
        packet.putLong("Revision", state.getLong("Revision"));
        packet.putLong("Inventory", state.getLong("Inventory"));
        packet.putString("Action", action);
        packet.putInt("Sequence", ++sequence);
        packet.putInt("Index", selected);
        packet.putInt("Page", number);
        packet.putInt("Auto", auto);
        packet.putString("Filter", filter);
        packet.putString("Focus", focus);
        packet.putString("Search", search);
        packet.putBoolean("Sort", sort);
        configure.accept(packet);
        pending = action;
        ArmoryNetwork.portable(null, packet);
    }
    void receive(CompoundTag msg) {
        if (!msg.getString("Token").equals(state.getString("Token"))) return;
        if (msg.contains("Error")) hint = msg.getString("Error");
        else {
            if (msg.getInt("Sequence") < sequence) return;
            state = msg;
            sequence = msg.getInt("Sequence");
            number = msg.getInt("Page");
            focus = msg.getString("Focus");
            if (pending.equals("settings")) {
                panelTheme = theme; hudTheme = hud;
                quickHudOnChange = hudOnChange; quickHudNearbyOnly = hudNearby; showSpecialHud = hudSpecial;
                showGunStatusHud = hudGunStatus;
                saveThemes.save(theme, hud, hudOnChange, hudNearby, hudSpecial, hudGunStatus);
                for (int i = 1; i < keys.length; i++) KEYS[i].setKey(keys[i]);
                KeyMapping.resetMapping();
                mc.options.save();
            }
            if (!pending.equals("page")) {
                sources = "";
                hint = "";
                candidate = -1;
                if (pending.equals("assign")) choosing = false;
                int start = selected / 3 * 3;
                while (selected > start && Loadout.cell(state, selected - 1).isEmpty()) selected--;
                selected = Math.min(selected, Loadout.rows(state) * 3 - 3 + selected % 3);
            }
        }
        pending = "";
        redraw = true;
    }
}
