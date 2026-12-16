package com.sighs.universalarmory.portable.client;

import com.sighs.apricityui.init.Element;
import java.util.List;
import static com.sighs.universalarmory.portable.client.PortableClient.KEYS;

final class Preferences {
    private final Desk d;
    private final PortableScreen ui;
    Preferences(Desk desk) { d = desk; ui = desk.ui; }
    void visual(Element parent, boolean hud) {
        d.text(parent, "title", hud ? "战斗显示  /  HUD 与轮盘" : "编排界面");
        var cards = d.box(parent, "wrap");
        for (int i = 0; i < 3; i++) {
            int choice = i;
            var card = d.box(cards, "column sample theme" + i + (i == (hud ? ui.hud : ui.theme) ? " sampleOn" : ""));
            var sketch = d.box(card, "sketch " + (hud ? "miniHud" : "miniPanel"));
            for (int j = 0; j < (i == 1 ? 6 : 3); j++) d.box(sketch, "block b" + j);
            String name = (hud ? List.of("侧轨", "浮岛", "信号仪表") : List.of("展台", "矩阵", "信号终端")).get(i);
            d.text(card, "value", (i == (hud ? ui.hud : ui.theme) ? "✓  " : "") + name);
            card.addEventListener("click", e -> ui.act(() -> { if (hud) ui.hud = choice; else ui.theme = choice; }));
        }
    }
    void keys(Element parent) {
        d.text(parent, "title", "按键映射");
        String[] names = {"武装模式 · 在控制页修改", "轮盘", "近战", "投掷", "交互", "上一格"};
        for (int i = 0; i < KEYS.length; i++) {
            int index = i;
            var line = d.box(parent, "row binding");
            d.text(line, "stretch", names[i]);
            d.button(line, ui.capture == i ? "按键 / Esc 取消" : ui.keys[i].getDisplayName().getString(), () -> ui.capture = index, ui.capture == i).setDisabled(i == 0);
        }
    }
    private void toggle(Element parent, String title, boolean value, String yes, String no, Runnable change) {
        var row = d.box(parent, "row binding");
        d.text(row, "stretch", title);
        d.button(row, value ? yes : no, change, value);
    }
    void collect(Element parent) {
        d.text(parent, "title", "战斗显示");
        toggle(parent, "快捷栏出现时机", ui.hudOnChange, "切换时", "常驻", () -> ui.hudOnChange = !ui.hudOnChange);
        toggle(parent, "快捷栏范围", ui.hudNearby, "相邻三格", "全部", () -> ui.hudNearby = !ui.hudNearby);
        toggle(parent, "近战与投掷状态", ui.hudSpecial, "显示", "隐藏", () -> ui.hudSpecial = !ui.hudSpecial);
        toggle(parent, "本模组枪械状态 HUD", ui.hudGunStatus, "开启", "关闭 · 使用 TaCZ HUD", () -> ui.hudGunStatus = !ui.hudGunStatus);
        d.text(parent, "title", "自动收纳");
        d.text(parent, "tag", "携带时转移真实物品，配件计入解锁池。");
        for (int i = 0; i < 3; i++) {
            int bit = 1 << i;
            var row = d.box(parent, "row binding");
            d.text(row, "stretch", List.of("弹药", "枪械", "配件").get(i));
            boolean enabled = (ui.auto & bit) != 0;
            d.button(row, enabled ? "开启" : "关闭", () -> ui.auto ^= bit, enabled);
        }
        d.button(parent, ui.auto == 7 ? "全部关闭" : "全部开启", () -> ui.auto = ui.auto == 7 ? 0 : 7);
    }
    void save(Element parent) {
        var tools = d.box(parent, "wrap tools");
        d.button(tools, "应用", () -> {
            if ((ui.auto & ~ui.state.getInt("Auto")) != 0) ui.ask("收纳将转移物品，配件无法取回为散件。继续？", () -> ui.send("settings"));
            else ui.send("settings");
        }, true);
        d.button(tools, "撤销", ui::restoreOptions);
        d.button(tools, "恢复默认", () -> {
            ui.theme = ui.auto = 0; ui.hud = 1;
            ui.hudOnChange = true; ui.hudNearby = ui.hudSpecial = false; ui.hudGunStatus = true;
            for (int i = 1; i < KEYS.length; i++) ui.keys[i] = KEYS[i].getDefaultKey();
        });
        if (ui.state.contains("Link")) d.button(tools, "解除连接", () -> ui.ask("解除后暂停收纳，原库引用不可用。", () -> ui.send("unbind")));
    }
}
