package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.universalarmory.portable.Loadout;
import com.sighs.universalarmory.portable.PortableItem;
import com.tacz.guns.api.item.IGun;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import static com.sighs.universalarmory.portable.client.PortableScreen.Page;

abstract class Desk extends KitView {
    final PortableScreen ui;
    final boolean narrow;
    final List<Choice> choices = new ArrayList<>();
    final boolean kit;
    record Choice(ItemStack item, int slot, String id, String count, boolean busy) {
        boolean gun() { return isGun(item); }
        String source() { return slot >= 0 ? "背包 " + (slot + 1) : busy ? "使用中" : id.isEmpty() ? "解锁池" : "军械库"; }
    }
    Desk(Document document, PortableScreen ui) {
        super(document, ui.state);
        this.ui = ui;
        kit = ui.page == Page.KIT;
        narrow = document.getViewportSize().width() < 1000;
        if (ui.bag) {
            for (int i = 0; i <= 40; i++) {
                if (!Loadout.bagSlot(i)) continue;
                ItemStack item = ui.mc.player.getInventory().getItem(i);
                if (item.isEmpty() || item.getItem() instanceof PortableItem || kit && !Loadout.ordinary(item)) continue;
                choices.add(new Choice(item.copy(), i, "", amount(item), false));
            }
        } else for (Tag entry : data.getList("Entries", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag)entry;
            ItemStack item = ItemStack.of(row.getCompound("Item"));
            if (!item.isEmpty() && (!kit || isGun(item))) choices.add(new Choice(item, -1,
                    row.getString("Id"), "×" + row.getString("Quantity"), row.getBoolean("Busy")));
        }
    }
    abstract void shell(Element root);
    abstract Element tile(Element parent, ItemStack item, String caption, String count, String style);
    abstract void compose(Element body);
    abstract void detail(Element body, Workshop workshop);
    abstract void settings(Element body, Preferences prefs);

    void render() {
        var root = document.getElementById("desk");
        root.setInnerHTML("");
        root.setAttribute("class", "kit theme" + ui.theme + " page" + ui.page + (narrow ? " narrow" : ""));
        if (ui.confirmation != null) {
            var dialog = box(root, "column dialog");
            text(dialog, "eyebrow", "待确认");
            text(dialog, "headline", ui.question);
            Element actions = box(dialog, "row");
            button(actions, "取消", () -> ui.confirmation = null);
            button(actions, "确认", () -> { var run = ui.confirmation; ui.confirmation = null; run.run(); }, true);
        } else {
            shell(root);
            if (!ui.hint.isBlank()) {
                com.sighs.apricityui.ui.ToastManager.show(ui.hint);
                ui.hint = "";
            }
        }
    }
    void content(Element body) {
        switch (ui.page) {
            case KIT, STORE -> compose(body);
            case DETAIL -> {
                if (data.contains("Gun")) detail(body, new Workshop(this));
                else text(body, "title", "正在读取配置，若引用失效请返回重选");
            }
            case OPTIONS -> settings(body, new Preferences(this));
        }
    }
    void nav(Element parent) {
        button(parent, "武装编排", () -> ui.navigate(Page.KIT), kit);
        button(parent, "远程库存", () -> ui.navigate(Page.STORE), ui.page == Page.STORE);
        button(parent, "偏好设置", () -> ui.navigate(Page.OPTIONS), ui.page == Page.OPTIONS);
        button(parent, "刷新", () -> { ui.candidate = -1; ui.send("page"); });
        button(parent, ui.page == Page.DETAIL ? "返回" : "关闭", ui::onClose);
    }
    String title() {
        return switch (ui.page) {
            case KIT -> "武装编排";
            case STORE -> "远程库存";
            case DETAIL -> "配置工坊";
            case OPTIONS -> "偏好设置";
        };
    }
    Element button(Element parent, String text, Runnable run) { return button(parent, text, run, false); }
    Element button(Element parent, String text, Runnable run, boolean selected) {
        var control = add(parent, "button", selected ? "action on" : "action", text);
        control.addEventListener("click", e -> {
            e.stopPropagation();
            if (!control.isDisabled()) ui.act(run);
        });
        return control;
    }
    Element scroll(Element parent, String key, String style) {
        var list = box(parent, "scroll " + style);
        ui.scrollers.put(key, list);
        return list;
    }
    void rows(Element parent) {
        var list = scroll(parent, "slots", "racks");
        for (int r = 0; r < Loadout.rows(data); r++) {
            var rack = box(list, "row rack");
            text(rack, "digit", String.valueOf(r + 1));
            for (int j = 0; j < 3; j++) {
                int index = r * 3 + j;
                var ref = Loadout.cell(data, index);
                var item = stack(index);
                boolean gap = ref.isEmpty();
                String style = "slot" + (index == ui.selected ? " chosen" : "");
                Element cell;
                if (item.isEmpty()) {
                    cell = box(rack, "column empty " + style);
                    text(cell, "plus", gap ? "+" : "!");
                    text(cell, "tag", gap ? address(index) + "   添加" : "引用失效");
                } else {
                    cell = tile(rack, item, badges(index), ref.getBoolean("Ready") ? "" : "不可用", style);
                    cell.setAttribute("title", name(item));
                }
                cell.addEventListener("contextmenu", e -> {
                    e.preventDefault(); e.stopPropagation();
                    ui.act(() -> { ui.selected = index; ui.choosing = false; ui.candidate = -1; });
                });
                cell.addEventListener("mousedown", e -> ui.drag = gap ? -1 : index);
                cell.addEventListener("mouseup", e -> {
                    if (ui.drag >= 0 && ui.drag != index) ui.act(() -> move(ui.drag, index));
                    ui.drag = -1;
                });
                cell.addEventListener("click", e -> ui.act(() -> {
                    if (ui.move >= 0) { move(ui.move, index); return; }
                    ui.selected = index;
                    ui.candidate = -1;
                    if (ref.contains("Id") && ref.getBoolean("Ready")) ui.detail(ref.getString("Id"));
                    else { ui.choosing = true; if (!gap && ref.contains("Slot")) ui.bag = true; }
                }));
                if (gap) break;
            }
        }
    }
    private void move(int from, int to) {
        ui.selected = from;
        ui.send("move", q -> q.putInt("To", to));
        ui.selected = to;
        ui.move = ui.candidate = -1;
    }
    void controls(Element parent) {
        int i = ui.selected;
        var ref = Loadout.cell(data, i);
        var line = box(parent, "wrap tools");
        text(line, "value", address(i));
        button(line, ui.bag ? "选枪械" : "选物品", () -> {
            ui.choosing = true;
            ui.candidate = -1;
            ui.bag = !ui.bag;
            if (!ui.bag) reload();
        }, true);
        if (ref.isEmpty()) return;
        button(line, "首选", () -> ui.send("prefer"));
        button(line, ui.move == i ? "取消移动" : "移动", () -> ui.move = ui.move == i ? -1 : i);
        for (String key : List.of("Melee", "Throw")) {
            int old = Loadout.find(data, key);
            String caption = key.equals("Throw") ? "投掷" : "近战";
            button(line, (old == i ? "取消" : "设为") + caption, () -> {
                if (old >= 0 && old != i) ui.ask("将" + caption + "从 " + address(old) + " 移至 " + address(i) + "？", () -> ui.send(key));
                else ui.send(key);
            }, old == i);
        }
        button(line, "清除", () -> ui.send("clear"));
    }
    void filters(Element parent) {
        var line = box(parent, "wrap filters");
        button(line, kit ? "库内枪械" : "军械库", () -> { ui.bag = false; reload(); }, !ui.bag);
        button(line, kit ? "背包物品" : "背包存入", () -> { ui.bag = true; ui.candidate = -1; }, ui.bag);
        if (ui.bag) {
            text(line, "tag", choices.size() + " 项");
            return;
        }
        if (!kit) {
            String[] ids = {"", "GUN", "AMMO", "ATTACHMENT", "PERK", "OTHER"};
            String[] labels = {"全部", "枪械", "弹药", "配件", "模组", "其他"};
            for (int i = 0; i < ids.length; i++) {
                String id = ids[i];
                button(line, labels[i], () -> { ui.filter = id; reload(); }, id.equals(ui.filter));
            }
        }
        if (kit && (ui.filter.equals("GUN") || ui.filter.startsWith("GUN:"))) {
            button(line, "全部枪种", () -> { ui.filter = "GUN"; reload(); }, ui.filter.equals("GUN"));
        }
        if (ui.filter.equals("GUN") || ui.filter.startsWith("GUN:")) {
            var categories = ui.state.getCompound("GunTypes");
            for (String id : new java.util.TreeSet<>(categories.getAllKeys())) {
                String filter = "GUN:" + id;
                String label = KitView.label(id) + " · " + categories.getInt(id);
                button(line, label, () -> { ui.filter = filter; reload(); }, filter.equals(ui.filter));
            }
        }
        var tools = box(line, "row search stretch");
        var field = add(tools, "input", "field stretch", "");
        field.setAttribute("placeholder", "名称 / 类型 / ID");
        field.setAttribute("type", "text");
        field.setValue(ui.search);
        button(tools, "搜索", () -> { ui.search = field.getValue().strip(); reload(); });
        button(tools, ui.sort ? "数量 ↓" : "默认序", () -> { ui.sort = !ui.sort; reload(); });
    }
    private void reload() { ui.number = 0; ui.candidate = -1; ui.send("page"); }
    void pager(Element parent) {
        if (ui.bag || !data.getBoolean("Online")) return;
        var line = box(parent, "row pager");
        button(line, "上一页", () -> { ui.number--; ui.candidate = -1; ui.send("page"); }).setDisabled(ui.number == 0);
        text(line, "tag", (ui.number + 1) + "   /   " + data.getInt("Pages"));
        button(line, "下一页", () -> { ui.number++; ui.candidate = -1; ui.send("page"); }).setDisabled(ui.number + 1 >= data.getInt("Pages"));
    }
    void browse(Element parent, boolean direct) {
        var items = scroll(parent, "results" + ui.page + ui.bag + ui.number, "results stretch");
        if (choices.isEmpty()) text(items, "tag", !ui.bag && !data.getBoolean("Online") ? "手持终端潜行右键军械库以连接" : "没有匹配的物品");
        for (int i = 0; i < choices.size(); i++) {
            int index = i;
            Choice choice = choices.get(i);
            var row = tile(items, choice.item(), choice.source(), choice.count(), "result" + (i == candidateIndex() ? " chosen" : ""));
            row.setAttribute("title", name(choice.item()));
            row.addEventListener("click", e -> ui.act(() -> {
                if (direct && kit && !choice.busy()) apply(choice);
                else ui.candidate = index;
            }));
            if (choice.gun() && choice.slot() < 0) {
                row.addEventListener("contextmenu", e -> {
                    e.preventDefault(); e.stopPropagation();
                    ui.act(() -> ui.detail(choice.id()));
                });
            }
            if (choice.busy()) text(row, "busy", "占用");
        }
    }
    void actions(Element parent, Choice c) {
        var actions = box(parent, "wrap operations");
        if (c.gun() && c.slot() < 0) button(actions, "详情", () -> ui.detail(c.id()));
        if (!c.busy() && (c.slot() >= 0 || !c.id().isBlank())) {
            button(actions, kit ? "引用到 " + address(ui.selected) : c.slot() >= 0 ? "存入" : "取出", () -> apply(c), true)
                    .setDisabled(!kit && !data.getBoolean("Online"));
        }
    }
    void apply(Choice c) {
        Runnable submit = () -> ui.send(kit ? "assign" : c.slot() >= 0 ? "deposit" : "withdraw", q -> {
            q.putString("Id", c.id()); q.putInt("Slot", c.slot());
            q.putString("Key", Loadout.fingerprint(c.item()));
            q.putInt("Amount", c.item().getMaxStackSize());
        });
        if (kit && !Loadout.cell(data, ui.selected).isEmpty()) ui.ask("用「" + name(c.item()) + "」替换 " + address(ui.selected) + " 的引用并清除原标记？", submit);
        else submit.run();
    }
    int candidateIndex() {
        if (ui.candidate >= 0 && ui.candidate < choices.size()) return ui.candidate;
        return (!kit || ui.choosing) && !choices.isEmpty() ? 0 : -1;
    }
    void inspect(Element parent) {
        int index = candidateIndex();
        Choice c = index < 0 ? null : choices.get(index);
        ItemStack stack = c == null ? (kit ? stack(ui.selected) : ItemStack.EMPTY) : c.item();
        if (stack.isEmpty()) {
            Choice firstGun = null, firstGoods = null;
            for (Choice choice : choices) {
                if (choice.gun() && firstGun == null) firstGun = choice;
                if (!choice.gun() && firstGoods == null) firstGoods = choice;
            }
            c = firstGun != null ? firstGun : firstGoods;
            if (c != null) stack = c.item();
        }
        if (stack.isEmpty()) {
            text(parent, "big", kit ? address(ui.selected) : "—");
            text(parent, "title", kit ? "等待编入" : "选择库存条目");
            text(parent, "tag", "选择枪械查看模型与配置，或选择背包物品查看数量与耐久");
            return;
        }
        art(platform(parent), stack);
        var meta = box(parent, "column info");
        text(meta, "eyebrow", c == null ? "当前装备  /  " + address(ui.selected) : c.source() + (c.gun() ? "" : "  " + c.count()));
        text(meta, "headline cut", name(stack));
        if (isGun(stack)) {
            var entry = gun(stack);
            var info = box(meta, "row");
            text(info, "tag", label(entry.type()) + "   /   当前 " + amount(stack) + "   /   " + reserve(stack));
            parts(info, entry);
            if (ui.theme == 2 || !kit) {
                var chart = box(meta, "column chart");
                for (var stat : com.sighs.universalarmory.gui.StatComparison.between(entry, stack)) {
                    var metric = box(chart, "row metric");
                    text(metric, "tag metricName", stat.label());
                    box(box(metric, "track stretch"), "fill").setAttribute("style", "width:" + stat.percent() + "%");
                    text(metric, "reading", String.format(java.util.Locale.ROOT, "%.2f", stat.value()));
                }
            }
        } else text(meta, "value", amount(stack));
        if (c != null) actions(meta, c);
        else if (Loadout.cell(data, ui.selected).contains("Id")) button(meta, "配置详情", () -> ui.detail(Loadout.cell(data, ui.selected).getString("Id")));
    }
    void rackHeader(Element parent) {
        int count = 0;
        for (int i = 0; i < Loadout.SIZE; i++) if (!Loadout.cell(data, i).isEmpty()) count++;
        var head = box(parent, "row rackHeader");
        text(head, "eyebrow stretch", "快捷栏   /   " + address(ui.selected));
        var meter = box(head, "row meter");
        for (int r = 0; r < 9; r++) box(meter, Loadout.cell(data, r * 3).isEmpty() ? "pip" : "pip full");
        text(head, "tag", count + " / 27");
    }
    void links(Element parent) {
        if (!kit) return;
        for (String role : List.of("Melee", "Throw")) {
            int index = Loadout.find(data, role);
            var line = box(parent, "row quick");
            boolean melee = role.equals("Melee");
            text(line, "value", PortableClient.label(melee ? 2 : 3));
            text(line, "tag stretch", melee ? "近战" : "投掷");
            if (index >= 0 && !stack(index).isEmpty()) art(line, stack(index));
            text(line, "tag", index < 0 ? "未指派" : address(index));
        }
    }
}
