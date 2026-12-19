package com.sighs.universalarmory.gui;

import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.screen.ApricityScreen;
import com.sighs.universalarmory.apricity.element.GunShowElement;
import com.sighs.universalarmory.armory.ArmoryClientState;
import com.sighs.universalarmory.armory.ArmoryEntries;
import com.sighs.universalarmory.armory.ArmoryEntry;
import com.sighs.universalarmory.armory.ArmoryItemIdentity;
import com.sighs.universalarmory.armory.ArmoryManager;
import com.sighs.universalarmory.armory.ArmoryNetwork;
import com.sighs.universalarmory.armory.ArmoryQuery;
import com.sighs.universalarmory.favorite.Favorites;
import com.sighs.universalarmory.favorite.RecentViews;
import com.sighs.universalarmory.template.GunTemplateCodecs;
import com.sighs.apricityui.ui.DialogWindow;
import com.sighs.apricityui.ui.ToastManager;
import com.sighs.universalarmory.armory.ArmoryRecipeQueries;
import com.sighs.universalarmory.util.PlainText;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

public final class ArmoryScreen extends ApricityScreen {
    private Document document;
    private long documentGeneration = -1;
    private long inventoryGeneration = -1;
    private final Deque<Route> history = new ArrayDeque<>();
    private Route route = new Route(Page.HOME, null, 0);
    private View view = View.GRID;
    private boolean grouped;
    private boolean filterOpen;
    private boolean selectMode;
    private final Set<String> selectedKeys = new LinkedHashSet<>();
    private GroupBy groupBy = GroupBy.TYPE;
    private final Set<String> collapsedGroups = new LinkedHashSet<>();
    private ArmoryQuery.Filter filter = ArmoryQuery.Filter.forKind(ArmoryItemIdentity.Kind.GUN);
    private String attachmentFilterLabel = "";
    private ArmoryQuery.Sort sort = ArmoryQuery.Sort.NAME;
    private boolean descending;
    private int pageSize = 6;
    private int detailTab;
    private int attachmentSlot;
    private String attachmentSearch = "";
    private Map<String, AttachmentOption> attachmentOptions = Map.of();
    private int depositPage;
    private String depositSearch = "";
    private int materialPage;
    private int viewportHeight;
    private Element contextMenuLayer;
    private final Map<Page, ArmoryQuery.Filter> pageFilters = new java.util.EnumMap<>(Page.class);
    private Page filterPage = Page.HOME;




    private long randomSeed = System.nanoTime();
    private boolean ended;
    private List<ArmoryEntry> catalogue = List.of();
    private CompoundTag requestedOptions;
    private int requestedPage = -1;
    private ItemStack previewStack;
    private ItemStack importPreviewStack;
    private String importDraft = "";
    private String importError = "";
    private String detailCodeDraft = "";
    private boolean equipmentPending;
    private DialogWindow equipmentDialog;
    private long handledOperation = -1;

    public ArmoryScreen() {
        super("uams/armory.html");
    }

    public void resetBoundView() {
        closeEquipmentDialog();
        history.clear();
        route = new Route(Page.HOME, null, 0);
        requestedOptions = null;
        requestedPage = -1;
        equipmentPending = false;
        previewStack = null;
        detailCodeDraft = "";
        renderPage();
    }

    @Override
    protected void init() {
        super.init();
        synchronizeDocument();
    }

    private Element editorGrid;
    private String gridScope;
    private double restoreScroll;

    @Override
    public void tick() {
        super.tick();
        if (editorGrid != null && restoreScroll > 0 && editorGrid.canScrollVertically()) {
            editorGrid.setScrollTop(restoreScroll);
            restoreScroll = 0;
        }
        synchronizeDocument();
        if (document != null && viewportHeight != (int) document.getViewportSize().height()) {
            viewportHeight = (int) document.getViewportSize().height();
            renderPage();
        }
        if (document != null && inventoryGeneration != ArmoryClientState.generation()) {
            inventoryGeneration = ArmoryClientState.generation();
            equipmentPending = false;
            CompoundTag snapshot = ArmoryClientState.snapshot();
            long response = snapshot.getLong("ResponseId");
            if (snapshot.contains("OperationResult") && handledOperation != response) {
                handledOperation = response;
                CompoundTag result = snapshot.getCompound("OperationResult");
                ItemStack stack = ItemStack.of(result.getCompound("Item"));
                if (route.page == Page.DETAIL && ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.GUN) {
                    CompoundTag focused = snapshot.getCompound("Focused");
                    route = new Route(Page.DETAIL, new ArmoryEntry(result.getString("Key"), stack,
                            new BigInteger(focused.getString("Quantity")), List.of(result.getString("Id")),
                            ArmoryEntry.Origin.INVENTORY, -1), 0);
                    previewStack = null;
                    draft = savedDraft = null;
                    sandbox = false;
                    detailCodeDraft = "";
                    RecentViews.record(stack);
                }
                ToastManager.show("操作完成：" + plainName(stack) + " ×" + result.getString("Quantity"));
            }
            if (snapshot.contains("Notice")) {
                ToastManager.show(snapshot.getString("Notice"));
            }
            renderPage();
        }
    }

    private void synchronizeDocument() {
        Document linked = getLinkedDocument();
        if (linked == null) {
            return;
        }
        if (document != linked || documentGeneration != linked.getRefreshGeneration()) {
            document = linked;
            documentGeneration = linked.getRefreshGeneration();
            Document.runWithContext(document, () -> {
                bindControls();
                renderPage();
            });
        }
    }

    private void bindControls() {
        action("nav-home", () -> navigate(Page.HOME));
        action("nav-inventory", () -> navigate(Page.INVENTORY));
        action("nav-catalogue", () -> navigate(Page.CATALOGUE));
        action("close", this::onClose);
        action("back", () -> {
            if (detailTab == 1) {
                finishEditor();
                return;
            }
            if (!equipmentPending && !history.isEmpty()) {
                closeEquipmentDialog();
                previewStack = null;
                detailCodeDraft = "";
                route = history.pop();
                renderPage();
            }
        });
        action("refresh", () -> {
            if (!equipmentPending) {
                randomSeed = System.nanoTime();
                catalogue = List.of();
                requestedOptions = null;
                renderPage();
            }
        });
    }

    private void navigate(Page page) {
        if (equipmentPending) {
            return;
        }
        closeEquipmentDialog();
        previewStack = null;
        detailCodeDraft = "";
        selectMode = false;
        selectedKeys.clear();
        history.push(route);
        route = new Route(page, null, 0);
        renderPage();
    }

    private void changePage(int direction) {
        if (!equipmentPending) {
            route = new Route(route.page, route.entry, Math.max(0, route.index + direction));
            renderPage();
        }
    }

    private void changePageTo(int page) {
        if (!equipmentPending) {
            route = new Route(route.page, route.entry, Math.max(0, page));
            renderPage();
        }
    }

    private void requestQuery() {
        if (equipmentPending || ArmoryClientState.position() == null) {
            return;
        }
        boolean browser = route.page != Page.HOME && route.page != Page.DETAIL && route.page != Page.IMPORT;
        ArmoryQuery.Sort order = route.page == Page.RECENT && sort == ArmoryQuery.Sort.NAME ? ArmoryQuery.Sort.RECENT : sort;
        CompoundTag options = com.sighs.universalarmory.armory.ArmoryQueryCodec.encode(
                browser ? filter : ArmoryQuery.Filter.all(), browser ? order : ArmoryQuery.Sort.NAME,
                browser && descending, route.page == Page.HOME ? 4 : pageSize);
        String source = route.page == Page.DETAIL || route.page == Page.IMPORT ? "INVENTORY" : route.page.name();
        options.putString("Source", source);
        if (browser && filter.favoriteOnly()) {
            net.minecraft.nbt.ListTag keys = new net.minecraft.nbt.ListTag();
            Favorites.global().getFavorites().stream()
                    .flatMap(stack -> java.util.stream.Stream.of(ArmoryItemIdentity.key(stack), ArmoryItemIdentity.resourceKey(stack)))
                    .distinct().sorted().forEach(key -> keys.add(net.minecraft.nbt.StringTag.valueOf(key)));
            options.put("FavoriteKeys", keys);
        }
        if (route.page == Page.HOME) {
            options.putLong("RandomSeed", randomSeed);
            options.put("FavoritePreviews", previews(Favorites.global().getFavorites()));
            options.put("RecentPreviews", previews(RecentViews.items()));
        } else if (route.page == Page.FAVORITE || route.page == Page.RECENT) {
            options.put("Previews", previews(route.page == Page.FAVORITE ? Favorites.global().getFavorites() : RecentViews.items()));
        } else if (route.page == Page.DETAIL && route.entry != null) {
            options.putString("FocusKey", focusKey(route.entry));
        }
        int index = browser ? route.index : 0;
        if (!options.equals(requestedOptions) || requestedPage != index) {
            requestedOptions = options.copy();
            requestedPage = index;
            ArmoryClientState.configure(options);
            ArmoryNetwork.request("refresh", -1, "", 0, index);
        }
    }

    private net.minecraft.nbt.ListTag previews(List<ItemStack> stacks) {
        net.minecraft.nbt.ListTag result = new net.minecraft.nbt.ListTag();
        stacks.forEach(stack -> result.add(stack.save(new CompoundTag())));
        return result;
    }

    private String focusKey(ArmoryEntry entry) {
        return entry.origin() == ArmoryEntry.Origin.CATALOGUE ? ArmoryNetwork.resourceKey(entry) : entry.key();
    }

    private void updateFocusedEntry() {
        if (route.page != Page.DETAIL || route.entry == null || ArmoryClientState.position() == null) {
            return;
        }
        CompoundTag focused = ArmoryClientState.snapshot().getCompound("Focused");
        if (!focused.getString("Key").equals(focusKey(route.entry))) {
            return;
        }
        ArmoryEntry old = route.entry;
        String id = focused.getString("Id");
        ItemStack stack = old.origin() == ArmoryEntry.Origin.INVENTORY && focused.contains("Item")
                ? ItemStack.of(focused.getCompound("Item")) : old.stack();
        route = new Route(route.page, new ArmoryEntry(old.key(), stack, new BigInteger(focused.getString("Quantity")),
                id.isEmpty() ? List.of() : List.of(id), old.origin(), old.recentOrder()), route.index);
    }

    private void updateAttachmentOptions() {
        Map<String, AttachmentOption> parsed = new LinkedHashMap<>();
        if (ArmoryClientState.position() != null) {
            CompoundTag snapshot = ArmoryClientState.snapshot();
            for (Tag value : snapshot.getList("AttachmentOptions", Tag.TAG_COMPOUND)) {
                CompoundTag tag = (CompoundTag) value;
                AttachmentOption option = parseAttachmentOption(tag);
                parsed.put(option.id(), option);
            }
        }
        attachmentOptions = Map.copyOf(parsed);
    }

    private AttachmentOption attachmentOption(String id) {
        if (ArmoryClientState.position() != null) {
            CompoundTag snapshot = ArmoryClientState.snapshot();
            for (Tag value : snapshot.getList("AttachmentOptions", Tag.TAG_COMPOUND)) {
                CompoundTag tag = (CompoundTag) value;
                if (id.equals(tag.getString("Id"))) {
                    return parseAttachmentOption(tag);
                }
            }
        }
        return attachmentOptions.get(id);
    }

    private AttachmentOption parseAttachmentOption(CompoundTag tag) {
        List<AttachmentSource> sources = new ArrayList<>();
        for (Tag sourceValue : tag.getList("Sources", Tag.TAG_COMPOUND)) {
            CompoundTag source = (CompoundTag) sourceValue;
            List<SourceAttachment> installed = new ArrayList<>();
            for (Tag attachmentValue : source.getList("Attachments", Tag.TAG_COMPOUND)) {
                CompoundTag attachment = (CompoundTag) attachmentValue;
                ItemStack sourceStack = ItemStack.of(attachment.getCompound("Item"));
                installed.add(new SourceAttachment(attachment.getString("Id"), attachment.getString("Slot"),
                        sourceStack, attachment.getBoolean("Target")));
            }
            ItemStack preview = ItemStack.of(source.getCompound("Item"));
            sources.add(new AttachmentSource(source.getString("Location"), source.getString("Label"),
                    source.getString("Kind"), source.getString("Slot"), source.getLong("Count"),
                    preview, List.copyOf(installed)));
        }
        return new AttachmentOption(tag.getString("Id"), tag.getString("Type"),
                tag.getLong("Unlocks"), tag.getLong("Occupied"), tag.getLong("Idle"), tag.getLong("Loose"),
                tag.getInt("State"), tag.getBoolean("Craftable"), tag.getString("Recipe"),
                tag.getString("Reason"), tag.getBoolean("Installed"), List.copyOf(sources));
    }

    private String attachmentStateLabel(AttachmentOption option, boolean installedHere) {
        if (installedHere) {
            return "已安装";
        }
        if (option == null) {
            return "状态同步中";
        }
        return switch (option.state()) {
            case 5 -> "可用 ×" + option.idle();
            case 4 -> "占用 · 可制造";
            case 3 -> "占用中 ×" + option.occupied();
            case 2 -> "可制造";
            default -> option.reason().isBlank() ? "不可用" : option.reason();
        };
    }

    private int fittedPageSize() {
        int width = (int) document.getViewportSize().width();
        int height = (int) document.getViewportSize().height();
        int resultWidth = Math.max(360, width - 276);
        int resultHeight = Math.max(180, height - 312);
        boolean gunOnly = filter.kinds().size() == 1 && filter.kinds().contains(ArmoryItemIdentity.Kind.GUN);
        boolean singleKind = filter.kinds().size() == 1;
        boolean ammoOnly = filter.kinds().size() == 1 && filter.kinds().contains(ArmoryItemIdentity.Kind.AMMO);
        int columns;
        int rowHeight;
        int cardWidth;
        if (view == View.LIST) {
            columns = 1;
            rowHeight = 62;
            cardWidth = resultWidth;
        } else if (view == View.TABLE) {
            columns = 1;
            rowHeight = 36;
            cardWidth = resultWidth;
        } else if (gunOnly) {
            cardWidth = view == View.COMPACT ? 170 : 230;
            columns = Math.max(2, (resultWidth - 12) / cardWidth);
            rowHeight = view == View.COMPACT ? 128 : 184;
        } else if (ammoOnly) {
            cardWidth = view == View.COMPACT ? 160 : 195;
            columns = Math.max(2, (resultWidth - 12) / cardWidth);
            rowHeight = 68;
        } else if (singleKind) {
            cardWidth = view == View.COMPACT ? 190 : 240;
            columns = Math.max(2, (resultWidth - 12) / cardWidth);
            rowHeight = ammoOnly ? 68 : 66;
        } else {
            cardWidth = view == View.COMPACT ? 170 : 230;
            columns = Math.max(2, (resultWidth - 12) / cardWidth);
            rowHeight = 184;
        }
        int rows = Math.max(2, resultHeight / rowHeight + 1);
        return Math.max(columns, Math.min(160, rows * columns));
    }

    private ArmoryQuery.Filter defaultFilter(Page page) {
        return page == Page.INVENTORY || page == Page.CATALOGUE
                ? ArmoryQuery.Filter.forKind(ArmoryItemIdentity.Kind.GUN) : ArmoryQuery.Filter.all();
    }

    private void syncFilterScope() {
        if (route.page == filterPage) {
            return;
        }
        pageFilters.put(filterPage, filter);
        filterPage = route.page;
        filter = pageFilters.getOrDefault(route.page, defaultFilter(route.page));
    }

    private void renderPage() {
        if (document == null) {
            return;
        }
        if (route.page != Page.DETAIL) {
            detailTab = 0;
            showCodes = true;
            sandbox = false;
            draft = savedDraft = null;
            comparison = null;
        }
        syncFilterScope();
        if (route.page == Page.FAVORITE && filter.favoriteOnly()) {
            filter = withFilter(filter.search(), filter.kinds(), filter.types(), filter.ownership(), false);
        }
        int fitted = fittedPageSize();
        if (pageSize != fitted) {
            pageSize = fitted;
            route = new Route(route.page, route.entry, 0);
        }
        requestQuery();
        updateFocusedEntry();
        updateAttachmentOptions();
        Document.runWithContext(document, () -> {
            closeContextMenu();
            Element content = element("content");
            content.setInnerHTML("");
            element("page-title").setTextContent(pageTitle());
            updateNav();
            element("connection").setAttribute("class", ArmoryClientState.position() == null ? "badge-2 badge-2-yellow" : "badge-2 badge-2-green");
            element("connection").setTextContent(ArmoryClientState.position() == null ? "预览模式" : "已绑定军械库");
            CompoundTag snapshot = ArmoryClientState.snapshot();
            element("summary").setTextContent("配置 " + snapshot.getInt("EntryCount") + " · 总量 " + snapshot.getString("TotalQuantity"));
            if (detailTab != 1) {
                editorGrid = null;
                restoreScroll = 0;
            }
            element("status-hint").setTextContent(route.page == Page.DETAIL ? "Esc 返回" : "左键打开 / 右键菜单 / Esc 返回");
            message(snapshot.contains("Error") ? snapshot.getString("Error") : route.page == Page.DETAIL ? "" : "左键打开枪械详情或条目操作菜单，右键打开快捷菜单。");
            boolean browserPage = route.page == Page.INVENTORY || route.page == Page.CATALOGUE
                    || route.page == Page.FAVORITE || route.page == Page.RECENT;
            if (browserPage && !filter.attachmentId().isBlank()) {
                element("message").setTextContent("仅显示可使用「" + attachmentFilterLabel + "」的枪械");
            }
            switch (route.page) {
                case HOME -> renderHome(content);
                case DETAIL -> renderDetails(content, route.entry);
                case IMPORT -> renderImport(content);
                default -> renderBrowser(content);
            }
        });
    }

    private List<ArmoryEntry> remoteEntries(String name) {
        List<ArmoryEntry> entries = new ArrayList<>();
        for (Tag value : ArmoryClientState.snapshot().getList(name, Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) value;
            ItemStack stack = ItemStack.of(tag.getCompound("Item"));
            String id = tag.getString("Id");
            if (!stack.isEmpty()) {
                entries.add(new ArmoryEntry(tag.getString("Key"), stack, new BigInteger(tag.getString("Quantity")),
                        id.isEmpty() ? List.of() : List.of(id), ArmoryEntry.Origin.valueOf(tag.getString("Origin")), tag.getInt("RecentOrder")));
            }
        }
        return List.copyOf(entries);
    }

    private List<ArmoryEntry> source(Page page) {
        if (ArmoryClientState.position() != null) {
            String remote = ArmoryClientState.snapshot().getString("Source");
            if (route.page == Page.HOME && remote.equals("HOME")) {
                return remoteEntries(switch (page) {
                    case FAVORITE -> "HomeFavorites";
                    case RECENT -> "HomeRecent";
                    case CATALOGUE -> "HomeCatalogue";
                    default -> "Entries";
                });
            }
            return remote.equals(page.name()) ? remoteEntries("Entries") : List.of();
        }
        if (page == Page.HOME) {
            return List.of();
        }
        if (page == Page.INVENTORY) {
            return List.of();
        }
        if (page == Page.FAVORITE) {
            return ArmoryEntries.remembered(Favorites.global().getFavorites(), ArmoryEntry.Origin.FAVORITE);
        }
        if (page == Page.RECENT) {
            return ArmoryEntries.remembered(RecentViews.items(), ArmoryEntry.Origin.RECENT);
        }
        if (catalogue.isEmpty()) {
            catalogue = ArmoryEntries.catalogue();
        }
        return catalogue;
    }











    private void openDetails(ArmoryEntry entry) {
        if (entry == null) {
            return;
        }
        if (entry.kind() != ArmoryItemIdentity.Kind.GUN) {
            openEntryActions(entry);
            return;
        }
        closeEquipmentDialog();
        history.push(route);
        RecentViews.record(entry.stack());
        previewStack = null;
        detailCodeDraft = "";
        route = new Route(Page.DETAIL, entry, 0);
        renderPage();
    }

    private void activateEntry(ArmoryEntry entry) {
        if (selectMode) {
            if (!selectedKeys.remove(entry.key())) {
                selectedKeys.add(entry.key());
            }
            renderPage();
            return;
        }
        openDetails(entry);
    }

    private void openEntryActions(ArmoryEntry entry) {
        if (entry == null) {
            return;
        }
        var viewport = document.getViewportSize();
        contextMenu(entry, new Position(viewport.width() / 2 - 150, viewport.height() / 2 - 120));
    }

    private boolean owns(ArmoryEntry entry) {
        return !entry.inventoryIds().isEmpty() && entry.origin() != ArmoryEntry.Origin.CATALOGUE;
    }

    private void contextMenu(ArmoryEntry entry, Position position) {
        closeContextMenu();
        boolean owned = owns(entry);
        Element layer = node(document.body, "div", "ua-menu-layer", "");
        Element menu = node(layer, "div", "menu ua-context-menu", "");
        node(menu, "div", "menu-label", typeLabel(entry) + " · " + entry.name());
        if (entry.kind() == ArmoryItemIdentity.Kind.GUN) {
            menuItem(menu, "打开详情", "Enter", true, () -> openDetails(entry));
            menuItem(menu, "复制改枪码", "Ctrl+C", true, () -> copyCode(entry));
            if (!entry.ammoId().isBlank()) {
                menuSeparator(menu);
                menuItem(menu, "领取同型弹药", "", true, () -> supplyAmmo(entry));
                menuItem(menu, "制作同型弹药", "", true, () -> openCraftDialog(ammoEntry(entry), null));
                if (owned) menuItem(menu, "消耗弹药补满弹匣", "R", !equipmentPending,
                        () -> submitEquipment("reload", entry, new CompoundTag()));
            }
        }
        if (entry.kind() == ArmoryItemIdentity.Kind.ATTACHMENT) {
            menuItem(menu, "图鉴中可用枪械", "", true, () -> showCompatibleGuns(entry, Page.CATALOGUE));
            menuItem(menu, "库存中可用枪械", "", true, () -> showCompatibleGuns(entry, Page.INVENTORY));
            menuSeparator(menu);
        }
        if (Favorites.global().supports(entry.stack())) {
            menuItem(menu, Favorites.global().containsFavorite(entry.stack()) ? "取消收藏" : "收藏配置", "*", true,
                    () -> toggleFavorite(entry));
        }
        if (entry.kind() != ArmoryItemIdentity.Kind.OTHER) {
            menuItem(menu, entry.kind() == ArmoryItemIdentity.Kind.GUN ? "添置此枪械配置…" : "制作此军备…", "", true,
                    () -> openCraftDialog(entry, null));
        }
        if (owned) {
            menuSeparator(menu);
            menuItem(menu, "取出一件", "1", true, () -> withdraw(entry, 1));
            menuItem(menu, "取出一组", "Shift", true, () -> withdraw(entry, entry.stack().getMaxStackSize()));
        }
        if (entry.origin() == ArmoryEntry.Origin.RECENT) {
            menuSeparator(menu);
            menuItemDanger(menu, "移出最近浏览", "Del", () -> {
                RecentViews.remove(entry.stack());
                renderPage();
            });
        }
        layer.addEventListener("click", event -> closeContextMenu());
        menu.addEventListener("click", event -> event.stopPropagation());
        contextMenuLayer = layer;
        menu.setAttribute("style", "left:" + Math.round(position.x) + "px;top:" + Math.round(position.y) + "px;");
        var viewport = document.getViewportSize();
        var rect = menu.getBoundingClientRect();
        double left = Math.max(8, Math.min(position.x, viewport.width() - rect.width - 8));
        double top = Math.max(8, Math.min(position.y, viewport.height() - rect.height - 8));
        menu.setAttribute("style", "left:" + Math.round(left) + "px;top:" + Math.round(top) + "px;");
    }

    private void menuItem(Element menu, String label, String shortcut, boolean enabled, Runnable action) {
        Element item = node(menu, "div", "menu-item" + (enabled ? "" : " disabled"), "");
        item.setAttribute("tabindex", enabled ? "0" : "-1");
        node(item, "span", "", label);
        if (shortcut != null && !shortcut.isBlank()) {
            node(item, "span", "menu-shortcut", shortcut);
        }
        if (enabled) {
            item.addEventListener("click", event -> {
                event.stopPropagation();
                closeContextMenu();
                try {
                    action.run();
                } catch (IllegalArgumentException exception) {
                    message(exception.getMessage());
                }
            });
        }
    }

    private void menuItemDanger(Element menu, String label, String shortcut, Runnable action) {
        Element item = node(menu, "div", "menu-item", "");
        item.setAttribute("tabindex", "0");
        node(item, "span", "text-danger", label);
        if (shortcut != null && !shortcut.isBlank()) {
            node(item, "span", "menu-shortcut", shortcut);
        }
        item.addEventListener("click", event -> {
            event.stopPropagation();
            closeContextMenu();
            try {
                action.run();
            } catch (IllegalArgumentException exception) {
                message(exception.getMessage());
            }
        });
    }

    private void menuSeparator(Element menu) {
        node(menu, "div", "menu-separator", "");
    }

    private void closeContextMenu() {
        if (contextMenuLayer != null) {
            contextMenuLayer.remove();
            contextMenuLayer = null;
        }
    }




    private WorkspaceStats.Metric metricFilter;
    private String itemOrder = "name";
    private boolean onlyStars;
    private boolean sandbox;
    private ItemStack draft;
    private ItemStack savedDraft;
    private Element comparison;

    private void variantChoices(Element panel, ArmoryEntry entry, ItemStack shown, AttachmentWorkspace.Variant slot, String query) {
        boolean local = sandbox || !owns(entry);
        node(panel, "p", "form-help", local ? "仅预览，不修改库存。" : "选择方案预装，点击“应用预装”保存。更换弹匣前需清空弹药。");
        Element controls = node(panel, "div", "ua-attach-search", "");
        WorkspaceStats base = new WorkspaceStats(shown, null);
        Element metric = node(controls, "select", "form-select ua-picker", "");
        option(metric, "", "全部属性");
        for (var m : WorkspaceStats.Metric.values()) if (Double.isFinite(base.get(m))) option(metric, m.name(), m.label);
        if (metricFilter != null && !Double.isFinite(base.get(metricFilter))) metricFilter = null;
        metric.setValue(metricFilter == null ? "" : metricFilter.name());
        metric.addEventListener("change", e -> {
            metricFilter = metric.getValue().isBlank() ? null : WorkspaceStats.Metric.valueOf(metric.getValue());
            renderPage();
        });
        Element order = node(controls, "select", "form-select ua-picker", "");
        option(order, "name", "名称排序");
        option(order, "favorite", "收藏优先");
        if (metricFilter != null) {
            option(order, "asc", "变化升序");
            option(order, "desc", "变化降序");
        }
        order.setValue(itemOrder.equals("available") || metricFilter == null && !itemOrder.equals("favorite") ? "name" : itemOrder);
        order.addEventListener("change", e -> { itemOrder = order.getValue(); renderPage(); });
        button(controls, onlyStars ? "★ 收藏" : "☆ 收藏", () -> { onlyStars = !onlyStars; renderPage(); });
        record Choice(int value, String label, ItemStack stack, boolean starred, double delta) {}
        List<Choice> choices = new ArrayList<>();
        for (int value : slot.choices()) {
            String label = slot.label() + " · " + slot.name(value);
            if (!(label + slot.id() + value).toLowerCase(Locale.ROOT).contains(query)) continue;
            ItemStack candidate = value == slot.selected() ? shown : slot.preview(shown, value);
            if (candidate.isEmpty()) continue;
            boolean starred = Favorites.global().containsFavorite(candidate);
            if (onlyStars && !starred) continue;
            double delta = metricFilter == null ? 0 : new WorkspaceStats(candidate, null).change(base, metricFilter);
            if (metricFilter != null && delta == 0) continue;
            choices.add(new Choice(value, label, candidate, starred, delta));
        }
        if (itemOrder.equals("favorite")) choices.sort(java.util.Comparator.comparing(Choice::starred).reversed());
        if (itemOrder.equals("asc")) choices.sort(java.util.Comparator.comparingDouble(Choice::delta));
        if (itemOrder.equals("desc")) choices.sort(java.util.Comparator.comparingDouble(Choice::delta).reversed());
        Element list = node(panel, "div", "ua-attach-list", "");
        editorGrid = list;
        int matches = choices.size();
        for (var choice : choices) {
            ItemStack candidate = choice.stack();
            boolean selected = choice.value() == slot.selected();
            Element row = node(list, "div", "ua-attach-row ua-attach-clickable status-5" + (selected ? " installed" : ""), "");
            com.sighs.universalarmory.apricity.element.SbwPartElement.append(document, row, slot, choice.value(), "ua-variant-model");
            Element main = node(row, "div", "ua-attach-main", "");
            node(main, "span", "ua-slot-name", choice.label());
            String state = selected ? "当前方案" : local ? "点击预览" : "点击预装";
            node(main, "span", "ua-attach-state ua-state-5", metricFilter == null ? state : state + " · " + delta(choice.delta()));
            node(row, "span", "ua-marker", selected ? "✓" : local ? "◇" : "●");
            row.addEventListener("mouseenter", event -> {
                if (editorGrid == list) Document.runWithContext(document, () -> compareStats(entry, shown, candidate));
            });
            row.addEventListener("mouseleave", event -> {
                if (editorGrid == list) Document.runWithContext(document, () -> compareStats(entry, shown, null));
            });
            Element star = node(row, "button", "ua-star", Favorites.global().containsFavorite(candidate) ? "★" : "☆");
            hoverHint(star, "收藏此方案的完整配置");
            star.addEventListener("click", event -> {
                event.stopPropagation();
                toggleFavorite(importedEntry(candidate));
            });
            row.addEventListener("click", event -> {
                if (selected || equipmentPending || editorGrid != list) return;
                pinPreview(entry, candidate.copy());
            });
        }
        if (matches == 0) node(list, "span", "ua-no-matches", "没有匹配的方案，请清空搜索。");
    }

    private void attachmentEditor(Element parent, ArmoryEntry entry, ItemStack shown, AttachmentWorkspace workspace) {
        var slots = workspace.slots();
        if (slots.isEmpty()) {
            node(parent, "p", "form-help", workspace.notice());
            return;
        }
        Element slotTabs = node(parent, "div", "ua-slot-tabs", "");
        for (int i = 0; i < slots.size(); i++) {
            int index = i;
            Element control = button(slotTabs, slots.get(i).label(), () -> editSlot(index));
            if (i == attachmentSlot) control.setAttribute("class", "button active");
            else if (slots.get(i) instanceof AttachmentWorkspace.Leveled) control.setAttribute("class", "button button-normal button-small perk-tab");
        }
        Element panel = node(parent, "div", "ua-attachment-slot", "");
        Element searchRow = node(panel, "div", "ua-attach-search", "");
        Element search = node(searchRow, "input", "form-input", "");
        search.setAttribute("type", "text");
        search.setAttribute("placeholder", slots.get(attachmentSlot) instanceof AttachmentWorkspace.Leveled ? "搜索兼容模组 / ID" : "搜索兼容配件 / ID");
        search.setValue(attachmentSearch);
        search.addEventListener("change", event -> {
            attachmentSearch = search.getValue();
            renderPage();
        });
        Element clear = button(searchRow, "清空", () -> {
            attachmentSearch = "";
            renderPage();
        });
        clear.setDisabled(attachmentSearch.isBlank());
        String query = attachmentSearch.strip().toLowerCase(Locale.ROOT);
        if (slots.get(attachmentSlot) instanceof AttachmentWorkspace.Leveled perk) {
            var editor = new PerkEditor(perk, shown, ArmoryClientState.snapshot(), query);
            var bar = node(panel, "div", "ua-perk-bar", "");
            node(bar, "strong", "ua-anno", editor.caption());
            editor.controls((caption, candidate) -> button(bar, caption, () -> pinPreview(entry, candidate))
                    .setDisabled(candidate == null || equipmentPending));
            button(searchRow, onlyStars ? "★" : "☆", () -> { onlyStars = !onlyStars; renderPage(); });
            Element list = node(panel, "div", "ua-attach-list", "");
            editorGrid = list;
            int matches = 0;
            for (var choice : editor.choices()) {
                boolean starred = Favorites.global().containsFavorite(choice.icon());
                if (onlyStars && !starred) continue;
                matches++;
                var row = node(list, "div", "ua-attach-row ua-attach-clickable status-5" + (choice.selected() ? " installed" : ""), "");
                preview(node(row, "div", "ua-slot-icon", ""), choice.icon()).setAttribute("class", "ua-slot-icon-item");
                var meta = node(row, "div", "ua-attach-main", "");
                node(meta, "span", "ua-slot-name", choice.name());
                node(meta, "span", "ua-attach-state " + (choice.available() ? "ua-state-5" : "ua-state-0"), choice.status());
                hoverHint(meta, PerkEditor.tooltip(choice.icon()));
                var star = node(row, "button", "ua-star", starred ? "★" : "☆");
                star.addEventListener("click", event -> { event.stopPropagation(); toggleFavorite(importedEntry(choice.icon())); });
                row.addEventListener("mouseenter", e -> Document.runWithContext(document, () -> compareStats(entry, shown, choice.preview())));
                row.addEventListener("mouseleave", e -> Document.runWithContext(document, () -> compareStats(entry, shown, null)));
                row.addEventListener("click", e -> {
                    if (editorGrid == list && !equipmentPending && !choice.selected()) pinPreview(entry, choice.preview());
                });
            }
            if (matches == 0) node(list, "span", "ua-no-matches", "没有匹配的模组");
            return;
        }
        if (slots.get(attachmentSlot) instanceof AttachmentWorkspace.Variant variant) {
            variantChoices(panel, entry, shown, variant, query);
            return;
        }
        var physical = (AttachmentWorkspace.Physical) slots.get(attachmentSlot);
        AttachmentType type = physical.type();
        IGun gun = IGun.getIGunOrNull(shown);
        var groups = physical.fittings(shown);
        if (!groups.isEmpty()) {
            var bar = node(panel, "div", "ua-perk-bar", "");
            for (var group : groups) {
                node(bar, "span", "ua-anno", group.label());
                var picker = node(bar, "select", "form-select", "");
                picker.setAttribute("style", "width: 180px; height: 28px");
                for (var choice : group.choices()) option(picker, String.valueOf(choice.id()), group.name(choice));
                group.choices().stream().filter(c -> c.selected()).findFirst().ifPresent(c -> picker.setValue(String.valueOf(c.id())));
                picker.setDisabled(equipmentPending);
                picker.addEventListener("change", event -> group.choices().stream()
                        .filter(c -> !c.selected() && String.valueOf(c.id()).equals(picker.getValue()))
                        .findFirst().ifPresent(c -> pinPreview(entry, c.preview())));
            }
        }
        List<ItemStack> compatible = physical.candidates(shown).stream()
                .sorted(java.util.Comparator.comparing(this::plainName)).toList();
        Element metric = node(searchRow, "select", "form-select ua-picker", "");
        option(metric, "", "全部属性");
        if (metricFilter == WorkspaceStats.Metric.SPREAD || metricFilter == WorkspaceStats.Metric.ZOOM) metricFilter = null;
        for (WorkspaceStats.Metric value : WorkspaceStats.Metric.values()) {
            if (value != WorkspaceStats.Metric.SPREAD && value != WorkspaceStats.Metric.ZOOM) option(metric, value.name(), value.label);
        }
        metric.setValue(metricFilter == null ? "" : metricFilter.name());
        metric.addEventListener("change", e -> {
            metricFilter = metric.getValue().isBlank() ? null : WorkspaceStats.Metric.valueOf(metric.getValue());
            renderPage();
        });
        Element order = node(searchRow, "select", "form-select ua-picker", "");
        option(order, "name", "名称排序");
        option(order, "available", "可用优先");
        option(order, "favorite", "收藏优先");
        if (metricFilter != null) {
            option(order, "asc", "变化升序");
            option(order, "desc", "变化降序");
        } else if (itemOrder.equals("asc") || itemOrder.equals("desc")) itemOrder = "name";
        order.setValue(itemOrder);
        order.addEventListener("change", e -> { itemOrder = order.getValue(); renderPage(); });
        button(searchRow, onlyStars ? "★ 收藏" : "☆ 收藏", () -> { onlyStars = !onlyStars; renderPage(); });
        ItemStack bare = shown.copy();
        gun.unloadAttachment(bare, type);
        WorkspaceStats baseline = new WorkspaceStats(bare, entry.gunData());
        Map<String, Double> changes = new LinkedHashMap<>();
        List<ItemStack> filtered = new ArrayList<>();
        for (ItemStack candidate : compatible) {
            String key = attachmentId(candidate);
            if (onlyStars && !Favorites.global().containsFavorite(candidate)) continue;
            if (!plainName(candidate).toLowerCase(Locale.ROOT).contains(query) && !key.contains(query)) continue;
            if (metricFilter != null) {
                ItemStack test = bare.copy();
                gun.installAttachment(test, candidate.copy());
                double change = new WorkspaceStats(test, entry.gunData()).change(baseline, metricFilter);
                if (change == 0) continue;
                changes.put(key, change);
            }
            filtered.add(candidate);
        }
        switch (itemOrder) {
            case "available" -> filtered.sort(java.util.Comparator.comparingInt(item -> {
                AttachmentOption choice = attachmentOptions.get(attachmentId(item));
                return choice == null ? 0 : -choice.state();
            }));
            case "favorite" -> filtered.sort(java.util.Comparator.comparing(item -> !Favorites.global().containsFavorite(item)));
            case "asc", "desc" -> filtered.sort(java.util.Comparator.comparingDouble(item ->
                    changes.get(attachmentId(item)) * (itemOrder.equals("asc") ? 1 : -1)));
        }
        node(searchRow, "span", "ua-attach-count", (filtered.size() == compatible.size() ? "" : filtered.size() + " / ") + compatible.size() + " 件");
        String scope = type.name() + ":" + query + metricFilter + itemOrder + onlyStars;
        restoreScroll = editorGrid != null && scope.equals(gridScope)
                ? Math.max(restoreScroll, editorGrid.getScrollTop()) : 0;
        gridScope = scope;
        Element list = node(panel, "div", "ua-attach-list", "");
        editorGrid = list;
        Set<String> seen = new LinkedHashSet<>();
        for (ItemStack candidate : filtered) {
            IAttachment attachment = IAttachment.getIAttachmentOrNull(candidate);
            if (attachment == null) {
                continue;
            }
            String id = attachment.getAttachmentId(candidate).toString();
            if (!seen.add(id)) {
                continue;
            }
            Element row = node(list, "div", "ua-attach-row ua-attach-clickable", "");
            row.setAttribute("tabindex", "0");
            Element icon = node(row, "div", "ua-slot-icon", "");
            ItemStack iconStack = candidate.copy();
            iconStack.setCount(1);
            Element iconPreview = preview(icon, iconStack);
            iconPreview.setAttribute("class", "ua-slot-icon-item");
            Element main = node(row, "div", "ua-attach-main", "");
            String name = attachmentName(ResourceLocation.tryParse(id));
            node(main, "span", "ua-slot-name", name);
            AttachmentOption option = attachmentOption(id);
            String currentId = attachmentId(gun.getAttachment(shown, type));
            boolean installedHere = id.equals(currentId);
            Element state = node(main, "span", "ua-attach-state"
                    + (option == null ? "" : " ua-state-" + option.state()), "");
            state.setTextContent(com.sighs.universalarmory.armory.TaczFittings.virtual(candidate)
                    ? installedHere ? "原厂件 · 已装" : "原厂件 · 免费" : attachmentStateLabel(option, installedHere));
            boolean locked = gun.hasAttachmentLock(shown) || entry.attachmentLocked();
            boolean canOperate = owns(entry) && !locked && !equipmentPending;
            String hint;
            if (installedHere) {
                hint = "点击卸下";
                row.setAttribute("class", "ua-attach-row ua-attach-clickable installed");
            } else if (option == null) {
                hint = "状态同步中";
            } else if (locked) {
                hint = "配件已锁定";
            } else if (!owns(entry)) {
                hint = "目标不在库";
            } else if (option.idle() > 0) {
                hint = physical.empty() ? "点击安装" : "点击更换";
            } else if (option.occupied() > 0) {
                hint = "点击选择来源";
            } else if (option.craftable()) {
                hint = "点击制造并安装";
            } else {
                hint = option.reason().isBlank() ? "不可用" : option.reason();
            }
            boolean starred = Favorites.global().containsFavorite(candidate);
            int status = option == null ? 0 : option.state();
            row.setAttribute("class", "ua-attach-row ua-attach-clickable status-" + status
                    + (installedHere ? " installed" : "") + (starred ? " starred" : ""));
            String marker = switch (status) {
                case 1 -> "×";
                case 2 -> "+";
                case 3 -> "↔";
                case 4 -> "↔+";
                case 5 -> "●";
                default -> "…";
            };
            node(row, "span", "ua-marker", installedHere ? "✓" : sandbox || draft != null ? "◇" : marker);
            Element star = node(row, "button", "ua-star", starred ? "★" : "☆");
            star.setAttribute("type", "button");
            star.addEventListener("click", event -> {
                event.stopPropagation();
                if (starred) Favorites.global().removeFavorite(candidate);
                else Favorites.global().addFavorite(candidate);
                renderPage();
            });
            if (sandbox || draft != null) {
                state.setTextContent(installedHere ? "预装中" : "可预览");
                row.setAttribute("class", "ua-attach-row ua-attach-clickable status-5" + (installedHere ? " installed" : "") + (starred ? " starred" : ""));
                state.setAttribute("class", "ua-attach-state ua-state-5");
            }
            Element statsPanel = comparison;
            row.addEventListener("mouseenter", event -> {
                if (statsPanel == comparison && editorGrid == list) Document.runWithContext(document,
                        () -> compareStats(entry, shown, simulate(shown, type, candidate, installedHere)));
            });
            row.addEventListener("mouseleave", event -> {
                if (statsPanel == comparison && editorGrid == list) Document.runWithContext(document, () -> compareStats(entry, shown, null));
            });
            hoverHint(row, name + " · " + (sandbox || draft != null ? "仅预览" : locked || !owns(entry) || status == 1 ? "可预装" : hint));
            row.addEventListener("click", event -> {
                if (equipmentPending) {
                    message("正在等待上一次操作完成。");
                    return;
                }
                if (sandbox || draft != null) {
                    pinPreview(entry, simulate(shown, type, candidate, installedHere));
                    return;
                }
                if (!installedHere && (locked || !owns(entry) || (option != null && option.state() == 1))) {
                    offerPreview(entry, simulate(shown, type, candidate, false),
                            locked ? "配件已锁定" : !owns(entry) ? "目标不在库" : attachmentStateLabel(option, false));
                    return;
                }
                if (installedHere) {
                    if (locked || !owns(entry)) {
                        message(locked ? "配件已锁定，无法卸下。" : "目标不在库，无法卸下。");
                        return;
                    }
                    CompoundTag operation = new CompoundTag();
                    operation.putString("Slot", type.name());
                    submitEquipment("uninstall", entry, operation);
                    return;
                }
                AttachmentOption clickOption = attachmentOption(id);
                if (clickOption == null) {
                    clickOption = option;
                }
                if (clickOption == null) {
                    message("配件状态仍在同步，请稍候。");
                    return;
                }
                if (!canOperate) {
                    message(locked ? "配件已锁定，无法操作。" : "目标不在库，无法操作。");
                    return;
                }
                if (clickOption.idle() > 0) {
                    installAttachment(entry, id, "auto", "");
                } else if (clickOption.occupied() > 0) {
                    openAttachmentSourceDialog(entry, clickOption, type, shown);
                } else if (clickOption.craftable()) {
                    installAttachment(entry, id, "", clickOption.recipe());
                } else {
                    message(clickOption.reason().isBlank() ? "该配件没有可用来源。" : clickOption.reason());
                }
            });
        }
        if (filtered.isEmpty()) {
            list.setAttribute("class", "ua-no-matches");
            node(list, "span", "", compatible.isEmpty() ? "该槽位没有兼容配件" : "没有匹配的配件，请更换关键词或清空搜索。");
        }
    }

    private String attachmentId(ItemStack stack) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        return attachment == null ? "" : String.valueOf(attachment.getAttachmentId(stack));
    }

    private String plainName(ItemStack stack) {
        return PlainText.strip(stack.getHoverName().getString());
    }

    private void installAttachment(ArmoryEntry entry, String attachmentId, String source, String recipe) {
        CompoundTag operation = new CompoundTag();
        operation.putString("Attachment", attachmentId);
        if (source != null && !source.isBlank()) {
            operation.putString("Source", source);
        }
        if (recipe != null && !recipe.isBlank()) {
            operation.putString("Recipe", recipe);
        }
        submitEquipment("install", entry, operation);
    }

    private void openAttachmentSourceDialog(ArmoryEntry entry, AttachmentOption option, AttachmentType type,
                                            ItemStack shown) {
        closeEquipmentDialog();
        double width = Math.min(Math.max(520, 258 * sourceColumns(option) + 32), document.getViewportSize().width() - 64);
        double height = sourceDialogHeight(option, document.getViewportSize().height());
        equipmentDialog = DialogWindow.open(document,
                DialogWindow.Options.of("安装来源 · " + attachmentName(ResourceLocation.tryParse(option.id())),
                        width, height, true), null);
        equipmentDialog.window().setAttribute("class", equipmentDialog.window().getAttribute("class")
                + " ua-equipment-dialog ua-source-dialog");
        Element body = equipmentDialog.content();
        body.setAttribute("class", body.getAttribute("class") + " ua-dialog-body");
        Element scroll = node(body, "div", "ua-dialog-scroll", "");
        if (option.sources().isEmpty()) {
            node(scroll, "p", "alert alert-warning", "没有可转移的来源。");
        } else {
            Element list = node(scroll, "div", "ua-source-list", "");
            int columns = sourceColumns(option);
            list.setAttribute("style", "grid-template-columns:repeat(" + columns + ",1fr)");
            int number = 0;
            for (AttachmentSource source : option.sources()) {
                boolean stacked = source.kind().equals("gun") && source.count() > 1;
                Element card = node(list, "div", "ua-source-card" + (stacked ? " disabled" : ""), "");
                card.setAttribute("tabindex", stacked ? "-1" : "0");
                Element head = node(card, "div", "ua-source-head", "");
                String label = PlainText.strip(source.label()).replaceFirst("^军械库 · ", "").replaceFirst(" · #[0-9A-Fa-f]+$", "");
                node(head, "span", "ua-source-kind", source.location().startsWith("player:") ? "背包" : "军械库 " + (++number));
                node(head, "span", "ua-source-title", label.replaceFirst("^背包槽位 ", "槽位 "));
                if (stacked) node(head, "span", "ua-source-count", "请先拆分 ×" + source.count());
                Element previewBox = node(card, "div", "ua-source-preview", "");
                if (!source.stack().isEmpty()) {
                    Element preview = preview(previewBox, source.stack());
                    preview.setAttribute("class", "ua-source-preview-item");
                } else {
                    node(previewBox, "span", "ua-muted", "无模型");
                }
                Element grid = node(card, "div", "ua-source-attachments", "");
                for (SourceAttachment attachment : source.attachments()) {
                    Element small = node(grid, "div", "ua-source-attachment"
                            + (attachment.target() ? " target" : ""), "");
                    Element iconBox = node(small, "div", "ua-source-attachment-icon", "");
                    if (!attachment.stack().isEmpty()) {
                        Element icon = preview(iconBox, attachment.stack());
                        icon.setAttribute("class", "ua-source-attachment-item");
                    }
                    hoverHint(small, (attachment.target() ? "待转移 · " : "") + attachment.slot() + " · "
                            + (attachment.stack().isEmpty() ? attachment.id() : plainName(attachment.stack())));
                }
                card.addEventListener("click", event -> {
                    if (equipmentPending) {
                        message("正在等待上一次操作完成。");
                        return;
                    }
                    if (stacked) {
                        message("来源枪械为堆叠状态，请先拆分为单件。");
                        return;
                    }
                    installAttachment(entry, option.id(), source.location(), "");
                });
            }
        }
        Element footer = node(body, "div", "ua-dialog-footer", "");
        node(footer, "span", "ua-dialog-note", "高亮为待转移项");
        Element actions = node(footer, "div", "ua-dialog-footer-actions", "");
        button(actions, "预装", () -> pinPreview(entry, simulate(shown, type,
                attachmentStack(ResourceLocation.tryParse(option.id())), false)));
        if (!option.craftable()) node(actions, "span", "ua-dialog-note", option.reason());
        Element craft = button(actions, "制造新份并安装",
                () -> installAttachment(entry, option.id(), "", option.recipe()));
        boolean disabled = !option.craftable() || equipmentPending;
        craft.setAttribute("class", "button button-normal button-small " + (disabled ? "ua-unavailable" : "ua-primary"));
        craft.setDisabled(disabled);
        button(actions, "取消", this::closeEquipmentDialog);
    }

    private int sourceColumns(AttachmentOption option) {
        int fit = (int) ((document.getViewportSize().width() - 110) / 222);
        return Math.max(1, Math.min(Math.min(5, fit), option.sources().size()));
    }

    private double sourceDialogHeight(AttachmentOption option, double viewportHeight) {
        int columns = sourceColumns(option);
        int rows = (option.sources().size() + columns - 1) / columns;
        return Math.min(viewportHeight - 40, 124 + 146 * Math.max(1, rows));
    }

    private void previewCode(ArmoryEntry entry, String text) {
        if (text.isBlank() || text.length() > 65536) {
            throw new IllegalArgumentException("无效的改枪码长度");
        }
        var codec = GunTemplateCodecs.armory();
        var template = codec.importCode(text.strip(), entry.stack());
        ItemStack stack = codec.createPreviewStack(template, entry.stack());
        if (!java.util.Objects.equals(ArmoryItemIdentity.resourceId(stack), entry.resourceId())) {
            throw new IllegalArgumentException("改枪码型号与当前枪械不同，请从改枪码导入页预览其他枪械");
        }
        if (ArmoryItemIdentity.isSuperbWarfareGun(entry.stack())) {
            if (entry.stack().getItem() != stack.getItem()) throw new IllegalArgumentException("改枪码来源不同");
            previewStack = com.sighs.universalarmory.template.ArmoryTemplateService.previewOn(entry.stack(), template);
        } else previewStack = stack;
        detailCodeDraft = text;
        renderPage();
    }

    private void openCraftDialog(ArmoryEntry entry, ItemStack blueprint) {
        if (entry == null) {
            message("该枪械未提供有效的弹药数据。");
            return;
        }
        closeEquipmentDialog();
        double width = Math.min(760, document.getViewportSize().width() - 64);
        double height = Math.min(680, document.getViewportSize().height() - 72);
        equipmentDialog = DialogWindow.open(document,
                DialogWindow.Options.of("添置 / 制作 · " + entry.name(), width, height, true), null);
        equipmentDialog.window().setAttribute("class", equipmentDialog.window().getAttribute("class")
                + " ua-equipment-dialog");
        Element body = equipmentDialog.content();
        body.setAttribute("class", body.getAttribute("class") + " ua-dialog-body");
        Element scroll = node(body, "div", "ua-dialog-scroll", "");
        Element footer = node(body, "div", "ua-dialog-footer", "");
        List<Recipe<?>> recipes = ArmoryRecipeQueries.forItem(minecraft == null ? null : minecraft.level, entry.stack());
        node(scroll, "p", "ua-dialog-hint", "产物存入当前军械库；材料优先从军械库取用，不足时使用背包材料，配方由服务端核验。");
        if (recipes.isEmpty()) {
            node(scroll, "p", "alert alert-warning", "当前没有可用的军备制作配方；不会凭空生成物品。");
            Element emptyFooter = node(footer, "div", "ua-dialog-footer-actions", "");
            button(emptyFooter, "关闭", this::closeEquipmentDialog);
            return;
        }
        Element selectRow = node(scroll, "div", "ua-dialog-field", "");
        node(selectRow, "label", "form-label", "选择配方");
        Element select = node(selectRow, "select", "form-select", "");
        for (Recipe<?> recipe : recipes) {
            ItemStack output = recipe.getResultItem(minecraft.level.registryAccess());
            option(select, recipe.getId().toString(), plainName(output) + " ×" + output.getCount() + " / 批");
        }
        select.setValue(recipes.get(0).getId().toString());
        Element description = node(scroll, "div", "ua-recipe-materials", "");
        Element materialControls = node(scroll, "div", "ua-material-controls", "");
        Element materialLabel = node(materialControls, "span", "ua-meta", "");
        Runnable showMaterials = () -> {
            description.setInnerHTML("");
            List<Ingredient> ingredients = new ArrayList<>();
            List<Integer> counts = new ArrayList<>();
            Recipe<?> selected = recipes.stream().filter(recipe -> recipe.getId().toString().equals(select.getValue())).findFirst().orElse(recipes.get(0));
            if (selected instanceof GunSmithTableRecipe gunRecipe) {
                gunRecipe.getInputs().forEach(input -> {
                    ingredients.add(input.getIngredient());
                    counts.add(input.getCount());
                });
            } else {
                selected.getIngredients().stream().filter(ingredient -> !ingredient.isEmpty()).forEach(ingredient -> {
                    ingredients.add(ingredient);
                    counts.add(1);
                });
            }
            int pages = Math.max(1, (ingredients.size() + 5) / 6);
            materialPage = Math.floorMod(materialPage, pages);
            materialLabel.setTextContent("材料 " + (materialPage + 1) + "/" + pages);
            for (int i = materialPage * 6; i < Math.min(ingredients.size(), materialPage * 6 + 6); i++) {
                ingredientDescription(description, ingredients.get(i), counts.get(i));
            }
        };
        button(materialControls, "上一组", () -> { materialPage--; showMaterials.run(); });
        button(materialControls, "下一组", () -> { materialPage++; showMaterials.run(); });
        select.addEventListener("change", event -> { materialPage = 0; showMaterials.run(); });
        materialPage = 0;
        showMaterials.run();
        Element row = node(scroll, "div", "ua-form-row", "");
        node(row, "label", "form-label", "制作批数");
        Element batches = node(row, "input", "form-input", "");
        batches.setAttribute("type", "number");
        batches.setAttribute("min", "1");
        batches.setAttribute("max", "64");
        batches.setValue("1");
        ItemStack configured = blueprint == null ? entry.stack() : blueprint.copy();
        boolean includeCode = entry.kind() == ArmoryItemIdentity.Kind.GUN
                && (blueprint != null || entry.origin() != ArmoryEntry.Origin.CATALOGUE);
        if (includeCode) {
            node(scroll, "p", "form-help", "将保留当前配件配置；额外配件也需要真实材料，替换下的配件退回库存。");
        }
        Element summary = node(footer, "span", "ua-dialog-note", "单次 1-64 批 · 可重复制作");
        Element footerActions = node(footer, "div", "ua-dialog-footer-actions", "");
        button(footerActions, "取消", this::closeEquipmentDialog);
        Element confirm = button(footerActions, "确认制作并存入", () -> {
            int amount = Integer.parseInt(batches.getValue().strip());
            if (amount < 1 || amount > 64) {
                throw new IllegalArgumentException("单次批数必须为 1 至 64，可重复制作");
            }
            CompoundTag operation = new CompoundTag();
            operation.putString("Recipe", select.getValue());
            operation.putInt("Batches", amount);
            if (includeCode) {
                operation.putString("Code", GunTemplateCodecs.share().exportCode(configured, entry.name()));
            }
            submitEquipment("craft", entry, operation);
        });
        confirm.setAttribute("class", "button button-normal button-small ua-primary");
        confirm.setDisabled(ArmoryClientState.position() == null || equipmentPending);
    }

    private void ingredientDescription(Element parent, Ingredient ingredient, int count) {
        String choices = Arrays.stream(ingredient.getItems()).map(stack -> plainName(stack))
                .distinct().limit(6).collect(Collectors.joining(" / "));
        node(parent, "p", "ua-meta", (choices.isEmpty() ? "未解析材料" : choices) + " ×" + count + " / 批");
    }

    private void option(Element select, String value, String label) {
        node(select, "option", "", label).setAttribute("value", value);
    }

    private ArmoryEntry ammoEntry(ArmoryEntry gun) {
        net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(gun.ammoId());
        if (id == null) {
            return null;
        }
        ItemStack stack = ArmoryItemIdentity.isSuperbWarfareGun(gun.stack())
                ? com.sighs.universalarmory.armory.SbwProfile.read(gun.stack()).ammo()
                : AmmoItemBuilder.create().setId(id).setCount(1).build();
        return stack.isEmpty() ? null : new ArmoryEntry(ArmoryItemIdentity.key(stack), stack, BigInteger.ZERO, List.of(), ArmoryEntry.Origin.CATALOGUE, -1);
    }

    private void supplyAmmo(ArmoryEntry entry) {
        if (entry.ammoId().isBlank()) {
            message("未找到弹药类型。");
            return;
        }
        CompoundTag operation = new CompoundTag();
        operation.putString("Ammo", entry.ammoId());
        operation.putInt("Amount", 64);
        submitEquipment("supply-ammo", entry, operation);
    }

    private void submitEquipment(String action, ArmoryEntry entry, CompoundTag operation) {
        if (equipmentPending || ArmoryClientState.position() == null) {
            message(equipmentPending ? "正在等待上一次操作完成。" : "请先右键绑定一个军械库。");
            return;
        }
        if (!action.equals("craft") && !action.equals("supply-ammo") && !owns(entry)) {
            message("该配置不在当前军械库中，请先添置或存入。");
            return;
        }
        closeEquipmentDialog();
        equipmentPending = true;
        ArmoryNetwork.operate(action, entry.inventoryIds().isEmpty() ? "" : entry.inventoryIds().get(0), operation, route.index);
        renderPage();
        message("正在等待服务端核验物品和材料…");
    }

    private void closeEquipmentDialog() {
        if (equipmentDialog != null) {
            equipmentDialog.close();
            equipmentDialog = null;
        }
    }



    private void openDepositDialog() {
        if (ArmoryClientState.position() == null) {
            message("请先右键绑定一个军械库，再从背包存入。");
            return;
        }
        if (minecraft == null || minecraft.player == null) {
            message("需要进入世界后才能读取玩家背包。");
            return;
        }
        closeEquipmentDialog();
        int available = 0;
        if (minecraft != null && minecraft.player != null) {
            for (int slot = 0; slot < minecraft.player.getInventory().getContainerSize(); slot++) {
                if (!minecraft.player.getInventory().getItem(slot).isEmpty()) {
                    available++;
                }
            }
        }
        int rows = Math.max(1, Math.min(25, available) / 4 + (Math.min(25, available) % 4 == 0 ? 0 : 1));
        double width = Math.min(960, document.getViewportSize().width() - 64);
        double height = Math.min(700, Math.max(380, 300 + rows * 64));
        equipmentDialog = DialogWindow.open(document,
                DialogWindow.Options.of("背包存入军械库", width, height, true), null);
        equipmentDialog.window().setAttribute("class", equipmentDialog.window().getAttribute("class")
                + " ua-equipment-dialog ua-deposit-dialog");
        Element body = equipmentDialog.content();
        body.setAttribute("class", body.getAttribute("class") + " ua-dialog-body");
        renderDepositBody(body);
    }

    private void renderDepositBody(Element body) {
        body.setInnerHTML("");
        List<Integer> slots = new ArrayList<>();
        if (minecraft != null && minecraft.player != null) {
            String query = depositSearch.strip().toLowerCase(Locale.ROOT);
            for (int slot = 0; slot < minecraft.player.getInventory().getContainerSize(); slot++) {
                ItemStack stack = minecraft.player.getInventory().getItem(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                String name = plainName(stack) + " " + ForgeRegistries.ITEMS.getKey(stack.getItem());
                if (query.isEmpty() || name.toLowerCase(Locale.ROOT).contains(query)) {
                    slots.add(slot);
                }
            }
        }
        Element header = node(body, "div", "ua-dialog-intro", "");
        node(header, "div", "ua-dialog-lead", "从玩家背包存入");
        node(header, "p", "ua-dialog-hint", "点击物品整组存入当前军械库；存入后物品归军械库所有，可随时取回。");
        Element searchRow = node(body, "div", "ua-toolbar-row ua-deposit-search", "");
        Element search = node(searchRow, "input", "form-input ua-search", "");
        search.setAttribute("type", "text");
        search.setAttribute("placeholder", "搜索背包物品");
        search.setValue(depositSearch);
        search.addEventListener("change", event -> {
            depositSearch = search.getValue();
            depositPage = 0;
            renderDepositBody(body);
        });
        Element count = node(searchRow, "span", "ua-toolbar-label", "可存入 " + slots.size() + " 件");
        count.setAttribute("class", "ua-deposit-count");
        Element actions = node(searchRow, "div", "ua-deposit-actions", "");
        button(actions, "存入全部", () -> {
            if (slots.isEmpty()) {
                message("背包没有可存入的物品。");
                return;
            }
            for (int slot : List.copyOf(slots)) {
                ArmoryNetwork.request("deposit", slot, "", Integer.MAX_VALUE, route.index);
            }
            depositSearch = "";
            closeEquipmentDialog();
            renderPage();
            message("已提交背包存入请求，物品会逐组进入军械库。");
        }).setDisabled(ArmoryClientState.position() == null);
        button(actions, "关闭", this::closeEquipmentDialog);

        if (slots.isEmpty()) {
            emptyState(body, depositSearch.isBlank() ? "背包空空如也" : "没有匹配的背包物品",
                    depositSearch.isBlank() ? "拾取或领取物品后再来存入" : "清空搜索后重试");
            return;
        }
        int pageSize = 25;
        int pages = Math.max(1, (slots.size() + pageSize - 1) / pageSize);
        depositPage = Math.floorMod(depositPage, pages);
        Element grid = node(body, "div", "ua-deposit-grid", "");
        for (int index : slots.subList(depositPage * pageSize, Math.min(slots.size(), (depositPage + 1) * pageSize))) {
            ItemStack stack = minecraft.player.getInventory().getItem(index);
            Element card = node(grid, "div", "ua-deposit-slot", "");
            card.setAttribute("tabindex", "0");
            Element preview = preview(card, stack);
            preview.setAttribute("class", "ua-deposit-preview");
            Element info = node(card, "div", "ua-deposit-info", "");
            node(info, "span", "ua-deposit-name", plainName(stack));
            node(info, "span", "ua-deposit-meta", "x" + stack.getCount() + " · 点击存入");
            card.addEventListener("click", event -> {
                ArmoryNetwork.request("deposit", index, "", Integer.MAX_VALUE, route.index);
                closeEquipmentDialog();
                renderPage();
                message("已提交存入：" + plainName(stack) + " x" + stack.getCount());
            });
        }
        Element pager = node(body, "div", "ua-deposit-pager", "");
        node(pager, "span", "", "背包第 " + (depositPage + 1) + " / " + pages + " 页");
        Element pagerActions = node(pager, "div", "ua-pager-actions", "");
        pageButton(pagerActions, "‹", () -> {
            depositPage--;
            renderDepositBody(body);
        }).setDisabled(depositPage <= 0);
        pageButton(pagerActions, "›", () -> {
            depositPage++;
            renderDepositBody(body);
        }).setDisabled(depositPage + 1 >= pages);
    }

    private void withdraw(ArmoryEntry entry, int count) {
        if (ArmoryClientState.position() == null || entry.inventoryIds().isEmpty()) {
            message("当前未绑定军械库或库存不足。");
            return;
        }
        ArmoryNetwork.request("withdraw", -1, entry.inventoryIds().get(0), count, route.index);
    }

    private void copyCode(ArmoryEntry entry) {
        Minecraft.getInstance().keyboardHandler.setClipboard(GunTemplateCodecs.share().exportCode(entry.stack(), entry.name()));
        message("改枪码已复制到剪贴板。");
    }

    private void toggleFavorite(ArmoryEntry entry) {
        if (Favorites.global().containsFavorite(entry.stack())) {
            Favorites.global().removeFavorite(entry.stack());
        } else {
            Favorites.global().addFavorite(entry.stack());
        }
        renderPage();
    }

    private Element preview(Element parent, ItemStack stack) {
        Element preview;
        if (ArmoryItemIdentity.kind(stack) == ArmoryItemIdentity.Kind.GUN) {
            preview = GunShowElement.icon(document, stack, "");
        } else {
            preview = new com.sighs.apricityui.element.Item(document);
            preview.setTextContent(stack.save(new CompoundTag()).toString());
        }
        preview.setAttribute("class", "ua-preview-item");
        parent.append(preview);
        return preview;
    }

    private Element node(Element parent, String tag, String css, String text) {
        Element element = Element.init(document.createElement(tag));
        if (!css.isEmpty()) {
            element.setAttribute("class", css);
        }
        if (!text.isEmpty()) {
            element.setTextContent(text);
        }
        parent.append(element);
        return element;
    }

    private Element button(Element parent, String text, Runnable action) {
        Element button = node(parent, "button", "button button-normal button-small", text);
        button.addEventListener("click", event -> {
            if (!button.isDisabled()) {
                try {
                    action.run();
                } catch (IllegalArgumentException exception) {
                    message(exception.getMessage());
                }
            }
        });
        return button;
    }

    private void action(String id, Runnable action) {
        element(id).addEventListener("click", event -> action.run());
    }

    private Element element(String id) {
        return document.getElementById(id);
    }

    private String value(String id) {
        return element(id).getValue().strip();
    }

    private Set<String> values(String id) {
        return Arrays.stream(value(id).replace('，', ',').split(",")).map(String::strip)
                .filter(value -> !value.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private BigInteger integer(String id, BigInteger fallback) {
        return value(id).isEmpty() ? fallback : new BigInteger(value(id));
    }

    private ArmoryQuery.Range range(String id) {
        double minimum = value(id + "-min").isEmpty() ? Double.NEGATIVE_INFINITY : Double.parseDouble(value(id + "-min"));
        double maximum = value(id + "-max").isEmpty() ? Double.POSITIVE_INFINITY : Double.parseDouble(value(id + "-max"));
        return new ArmoryQuery.Range(minimum, maximum);
    }



    private void message(String text) {
        element("message").setTextContent(text);
    }

    // ------------------------------------------------------------------
    // Page rendering
    // ------------------------------------------------------------------

    private String pageTitle() {
        return switch (route.page) {
            case HOME -> "主页";
            case INVENTORY -> "库存管理";
            case CATALOGUE -> "军备总览 / 图鉴";
            case FAVORITE -> "军备总览 / 收藏夹";
            case RECENT -> "军备总览 / 最近浏览";
            case IMPORT -> "军备总览 / 改枪码导入";
            case DETAIL -> route.entry == null ? "枪械详情" : route.entry.name();
        };
    }

    private void updateNav() {
        boolean home = route.page == Page.HOME;
        boolean inventory = route.page == Page.INVENTORY;
        boolean catalogue = route.page == Page.CATALOGUE || route.page == Page.FAVORITE
                || route.page == Page.RECENT || route.page == Page.IMPORT;
        if (route.page == Page.DETAIL && route.entry != null) {
            inventory = route.entry.origin() == ArmoryEntry.Origin.INVENTORY;
            catalogue = !inventory;
        }
        setNav("nav-home", home);
        setNav("nav-inventory", inventory);
        setNav("nav-catalogue", catalogue);
    }

    private void setNav(String id, boolean active) {
        Element nav = element(id);
        if (nav != null) {
            nav.setAttribute("class", active ? "tab active" : "tab");
        }
    }

    private Element panel(Element parent, String extra) {
        return node(parent, "section", "panel " + extra, "");
    }

    private void panelHead(Element panel, String title, String actionLabel, Runnable action) {
        Element head = node(panel, "div", "panel-header" + (actionLabel == null ? "" : " has-action"), "");
        node(head, "span", "ua-panel-title", title);
        if (actionLabel != null) {
            button(head, actionLabel, action);
        }
    }

    private Element panelBody(Element panel) {
        return node(panel, "div", "panel-body", "");
    }

    private void statTile(Element parent, String value, String label) {
        Element tile = node(parent, "div", "stat ua-stat", "");
        node(tile, "div", "stat-value", value);
        node(tile, "div", "stat-label", label);
    }

    private void emptyState(Element parent, String title, String text) {
        emptyState(parent, title, text, null, null);
    }

    private void emptyState(Element parent, String title, String text, String actionLabel, Runnable action) {
        Element box = node(parent, "div", "empty-state ua-empty", "");
        node(box, "div", "empty-state-icon ua-empty-icon", "");
        node(box, "div", "empty-state-title", title);
        node(box, "p", "empty-state-text", text);
        if (actionLabel != null && action != null) {
            Element actions = node(box, "div", "empty-state-actions ua-empty-actions", "");
            Element control = button(actions, actionLabel, action);
            control.setAttribute("class", "button button-normal button-small ua-empty-action");
        }
    }

    private String typeLabel(ArmoryEntry entry) {
        if (entry.kind() == ArmoryItemIdentity.Kind.AMMO) {
            String ammo = entry.ammoId().isBlank() ? String.valueOf(entry.resourceId()) : entry.ammoId();
            return ammo.isBlank() ? "弹药" : ammoLabel(ammo);
        }
        return typeLabel(entry.type());
    }

    private String ammoLabel(String id) {
        net.minecraft.resources.ResourceLocation location = net.minecraft.resources.ResourceLocation.tryParse(id);
        if (location != null) {
            try {
                ItemStack stack = AmmoItemBuilder.create().setId(location).setCount(1).build();
                if (!stack.isEmpty()) {
                    String name = plainName(stack);
                    if (readableName(name)) {
                        return name;
                    }
                }
            } catch (Throwable ignored) {
                // Fall through to the readable id.
            }
            String path = location.getPath().replace('_', ' ');
            if (!path.isBlank()) {
                return path;
            }
        }
        return id == null || id.isBlank() ? "弹药" : id;
    }

    private boolean readableName(String name) {
        return name != null && !name.isBlank()
                && !name.startsWith("item.")
                && !name.startsWith("tacz:")
                && !name.contains("attachment.")
                && !name.contains(".name");
    }

    private String typeLabel(String type) {
        if (type == null || type.isBlank()) {
            return "未知";
        }
        if (type.startsWith("SBW:")) {
            return com.sighs.universalarmory.armory.SbwLabels.gunType(type.substring(4));
        }
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "rifle" -> "突击步枪";
            case "smg" -> "冲锋枪";
            case "sniper" -> "狙击步枪";
            case "dmr" -> "精确射手步枪";
            case "shotgun" -> "霰弹枪";
            case "mg" -> "机枪";
            case "pistol" -> "手枪";
            case "rpg" -> "发射器";
            case "muzzle" -> "枪口";
            case "barrel" -> "枪管";
            case "grip" -> "握把";
            case "scope" -> "瞄具";
            case "stock" -> "枪托";
            case "extended_mag" -> "弹匣";
            case "laser" -> "激光";
            default -> type;
        };
    }

    private String shortCode(ArmoryEntry entry) {
        int hash = entry.key().hashCode();
        return String.format("#%04X", (hash ^ (hash >>> 16)) & 0xFFFF);
    }

    private String originLabel(ArmoryEntry entry) {
        return switch (entry.origin()) {
            case INVENTORY -> "库存";
            case CATALOGUE -> "图鉴";
            case FAVORITE -> "收藏";
            case RECENT -> "最近浏览";
            case IMPORT -> "改枪码预览";
        };
    }

    private void resetPage() {
        collapsedGroups.clear();
        route = new Route(route.page, route.entry, 0);
        renderPage();
    }

    private void switchKind(ArmoryItemIdentity.Kind kind) {
        filter = new ArmoryQuery.Filter(filter.search(), Set.of(kind), Set.of(), filter.namespaces(),
                Set.of(), filter.ownership(), filter.attachments(), filter.locked(), filter.favoriteOnly(),
                filter.minimumQuantity(), filter.maximumQuantity(), filter.damage(), filter.rpm(),
                filter.weight(), "");
        attachmentFilterLabel = "";
        resetPage();
    }

    private ArmoryQuery.Filter resetFilter() {
        if (route.page == Page.FAVORITE || route.page == Page.RECENT) {
            return ArmoryQuery.Filter.all();
        }
        ArmoryItemIdentity.Kind kind = filter.kinds().size() == 1
                ? filter.kinds().iterator().next() : ArmoryItemIdentity.Kind.GUN;
        return ArmoryQuery.Filter.forKind(kind);
    }

    private ArmoryQuery.Filter withFilter(String search, Set<ArmoryItemIdentity.Kind> kinds, Set<String> types,
                                          ArmoryQuery.Ownership ownership, boolean favoriteOnly) {
        return withFilter(search, kinds, types, filter.ammoIds(), ownership, favoriteOnly);
    }

    private ArmoryQuery.Filter withFilter(String search, Set<ArmoryItemIdentity.Kind> kinds, Set<String> types,
                                          Set<String> ammoIds, ArmoryQuery.Ownership ownership, boolean favoriteOnly) {
        return new ArmoryQuery.Filter(search, kinds, types, filter.namespaces(), ammoIds,
                ownership, filter.attachments(), filter.locked(), favoriteOnly,
                filter.minimumQuantity(), filter.maximumQuantity(), filter.damage(), filter.rpm(),
                filter.weight(), filter.attachmentId());
    }

    private void switchTab(Page page) {
        closeEquipmentDialog();
        previewStack = null;
        selectMode = false;
        selectedKeys.clear();
        route = new Route(page, null, 0);
        renderPage();
    }

    private void showCompatibleGuns(ArmoryEntry attachment, Page page) {
        if (attachment.kind() != ArmoryItemIdentity.Kind.ATTACHMENT) {
            return;
        }
        String attachmentId = String.valueOf(attachment.resourceId());
        if (attachmentId.isBlank() || "null".equals(attachmentId)) {
            message("无法解析配件 ID");
            return;
        }
        attachmentFilterLabel = attachment.name();
        ArmoryQuery.Filter next = ArmoryQuery.Filter.forAttachment(attachmentId);
        pageFilters.put(page, next);
        if (route.page == page) {
            filter = next;
            filterPage = page;
        }
        switchTab(page);
    }

    // ------------------------------------------------------------------
    // Home
    // ------------------------------------------------------------------

    private void renderHome(Element content) {
        Element home = node(content, "div", "ua-home", "");
        List<ArmoryEntry> inventory = source(Page.HOME);

        Element hero = panel(home, "ua-home-hero");
        panelHead(hero, "库存 · 概览", "进入库存 >", () -> navigate(Page.INVENTORY));
        Element heroBody = panelBody(hero);
        ArmoryEntry featured = inventory.stream()
                .filter(entry -> entry.kind() == ArmoryItemIdentity.Kind.GUN)
                .findFirst().orElse(inventory.isEmpty() ? null : inventory.get(0));
        if (featured == null) {
            emptyState(heroBody, "库存空空如也", "去图鉴添置第一把枪，或从玩家背包存入",
                    "打开图鉴", () -> navigate(Page.CATALOGUE));
        } else {
            Element preview = preview(heroBody, featured.stack());
            preview.setAttribute("class", "ua-hero-preview");
            Element head = node(heroBody, "div", "ua-hero-head", "");
            Element info = node(head, "div", "", "");
            node(info, "div", "ua-hero-name", featured.name());
            node(info, "div", "ua-hero-sub", typeLabel(featured) + " · " + shortCode(featured)
                    + " · 配件 " + featured.attachmentCount());
            node(head, "span", "ua-anno", "库存 " + featured.quantity());
            Element stats = node(heroBody, "div", "ua-hero-stats", "");
            CompoundTag snapshot = ArmoryClientState.snapshot();
            boolean boundHome = ArmoryClientState.position() != null && snapshot.getString("Source").equals("HOME");
            long gunCount = boundHome ? snapshot.getInt("GunCount")
                    : inventory.stream().filter(entry -> entry.kind() == ArmoryItemIdentity.Kind.GUN).count();
            long ammoCount = boundHome ? snapshot.getInt("AmmoCount")
                    : inventory.stream().filter(entry -> entry.kind() == ArmoryItemIdentity.Kind.AMMO).count();
            long attachmentCount = boundHome ? snapshot.getInt("AttachmentCount")
                    : inventory.stream().filter(entry -> entry.kind() == ArmoryItemIdentity.Kind.ATTACHMENT).count();
            statTile(stats, String.valueOf(gunCount), "枪械");
            statTile(stats, String.valueOf(ammoCount), "弹药");
            statTile(stats, String.valueOf(attachmentCount), "配件");
        }

        Element favouritePanel = panel(home, "ua-home-fav");
        panelHead(favouritePanel, "收藏夹 · 随机", "换一批", () -> {
            randomSeed = System.nanoTime();
            renderPage();
        });
        Element favouriteBody = panelBody(favouritePanel);
        List<ArmoryEntry> favourites = new ArrayList<>(source(Page.FAVORITE));
        Collections.shuffle(favourites, new Random(randomSeed));
        if (favourites.isEmpty()) {
            emptyState(favouriteBody, "还没有收藏", "在任意枪械上按 * 收藏");
        } else {
            Element grid = node(favouriteBody, "div", "ua-cards ua-cards-3", "");
            favourites.stream().limit(3).forEach(entry -> itemCard(grid, entry, true, false));
        }

        Element recentPanel = panel(home, "ua-home-recent");
        panelHead(recentPanel, "最近浏览", "查看全部", () -> navigate(Page.RECENT));
        Element recentBody = panelBody(recentPanel);
        List<ArmoryEntry> recents = source(Page.RECENT);
        if (recents.isEmpty()) {
            emptyState(recentBody, "暂无浏览记录", "浏览过的枪械会出现在这里");
        } else {
            Element list = node(recentBody, "div", "ua-recent list-group", "");
            recents.stream().limit(6).forEach(entry -> recentRow(list, entry));
        }

        Element addPanel = panel(home, "ua-home-add");
        panelHead(addPanel, "添置 · 随机推荐", "打开军备总览 >", () -> navigate(Page.CATALOGUE));
        Element addBody = panelBody(addPanel);
        List<ArmoryEntry> suggestions = source(Page.CATALOGUE).stream()
                .filter(entry -> entry.kind() == ArmoryItemIdentity.Kind.GUN)
                .collect(Collectors.toCollection(ArrayList::new));
        Collections.shuffle(suggestions, new Random(randomSeed + 1));
        if (suggestions.isEmpty()) {
            emptyState(addBody, "没有可添置的枪械", "图鉴已全部收集");
        } else {
            Element row = node(addBody, "div", "ua-add-row", "");
            suggestions.stream().limit(4).forEach(entry -> addCard(row, entry));
        }
    }

    private void itemCard(Element parent, ArmoryEntry entry, boolean favourite, boolean compact) {
        switch (entry.kind()) {
            case GUN -> gunCard(parent, entry, favourite, compact);
            case AMMO, ATTACHMENT, PERK, OTHER -> miniCard(parent, entry, favourite, compact);
        }
    }

    private void gunCard(Element parent, ArmoryEntry entry, boolean favourite, boolean compact) {
        boolean selected = selectedKeys.contains(entry.key());
        Element card = node(parent, "div", "card ua-card ua-gun-card"
                + (compact ? " ua-gun-card-compact" : "") + (selected ? " selected" : ""), "");
        card.setAttribute("tabindex", "0");
        Element preview = preview(card, entry.stack());
        preview.setAttribute("class", "ua-card-preview ua-gun-preview");
        node(card, "span", "ua-card-name", entry.name());
        node(card, "span", "ua-card-meta", typeLabel(entry) + " · " + shortCode(entry));
        Element foot = node(card, "div", "ua-card-foot", "");
        node(foot, "span", "", "x" + entry.quantity());
        node(foot, "span", favourite ? "ua-fav-mark" : "ua-anno",
                favourite ? "* 收藏" : "配件 " + entry.attachmentCount());
        if (selected) {
            node(foot, "span", "ua-selected-mark", "V");
        }
        bindEntry(card, entry);
    }

    private void miniCard(Element parent, ArmoryEntry entry, boolean favourite, boolean compact) {
        boolean selected = selectedKeys.contains(entry.key());
        String kindClass = switch (entry.kind()) {
            case AMMO -> " ua-ammo-card";
            case ATTACHMENT -> " ua-attachment-card";
            default -> " ua-other-card";
        };
        Element card = node(parent, "div", "card ua-mini-card" + kindClass
                + (compact ? " ua-mini-card-compact" : "") + (selected ? " selected" : ""), "");
        card.setAttribute("tabindex", "0");
        Element preview = preview(card, entry.stack());
        preview.setAttribute("class", "ua-mini-preview");
        Element info = node(card, "div", "ua-mini-info", "");
        node(info, "span", "ua-card-name", entry.name());
        if (entry.kind() == ArmoryItemIdentity.Kind.AMMO) {
            node(info, "span", "ua-mini-meta", "库存 x" + entry.quantity());
        } else if (entry.kind() == ArmoryItemIdentity.Kind.OTHER) {
            node(info, "span", "ua-mini-meta", typeLabel(entry) + " · x" + entry.quantity());
        }
        if (favourite) {
            node(card, "span", "ua-mini-fav", "*");
        }
        if (selected) {
            node(card, "span", "ua-selected-mark", "V");
        }
        bindEntry(card, entry);
    }

    private void addCard(Element parent, ArmoryEntry entry) {
        Element card = node(parent, "div", "card ua-add-card", "");
        card.setAttribute("tabindex", "0");
        Element preview = preview(card, entry.stack());
        preview.setAttribute("class", "ua-card-preview");
        Element info = node(card, "div", "ua-add-info", "");
        node(info, "span", "ua-card-name", entry.name());
        node(info, "span", "ua-card-meta", typeLabel(entry) + " · " + originLabel(entry));
        bindEntry(card, entry);
    }

    private void recentRow(Element parent, ArmoryEntry entry) {
        Element row = node(parent, "div", "ua-recent-row list-group-item", "");
        row.setAttribute("tabindex", "0");
        node(row, "span", "ua-recent-name", entry.name());
        node(row, "span", "ua-recent-code", shortCode(entry));
        node(row, "span", "ua-recent-when", entry.recentOrder() >= 0 ? "#" + entry.recentOrder() : "刚刚");
        bindEntry(row, entry);
    }

    private void bindEntry(Element element, ArmoryEntry entry) {
        element.addEventListener("click", event -> activateEntry(entry));
        element.addEventListener("contextmenu", event -> {
            event.preventDefault();
            event.stopPropagation();
            Position position = event instanceof MouseEvent mouse
                    ? new Position(mouse.clientX, mouse.clientY) : Position.ZERO;
            contextMenu(entry, position);
        });
    }

    // ------------------------------------------------------------------
    // Inventory / catalogue
    // ------------------------------------------------------------------

    private void renderBrowser(Element content) {
        Element browser = node(content, "div", "ua-browser", "");
        renderRail(browser);
        Element main = node(browser, "div", "ua-browse", "");
        if (route.page != Page.INVENTORY) {
            renderSubtabs(main);
        }
        renderToolbar(main);
        Element results = node(main, "div", "ua-results", "");
        Element resultsInner = node(results, "div", "ua-results-inner", "");
        List<ArmoryEntry> entries;
        int current;
        int pages;
        int total;
        if (ArmoryClientState.position() != null) {
            CompoundTag snapshot = ArmoryClientState.snapshot();
            entries = source(route.page);
            current = snapshot.getInt("Page");
            pages = Math.max(1, snapshot.getInt("PageCount"));
            total = snapshot.getInt("MatchCount");
            if (snapshot.getString("Source").equals(route.page.name())
                    && snapshot.getInt("RequestedPage") == route.index) {
                route = new Route(route.page, route.entry, current);
            }
        } else {
            Set<String> favourites = Favorites.global().getFavorites().stream()
                    .map(ArmoryItemIdentity::key).collect(Collectors.toSet());
            ArmoryQuery.Page page = ArmoryQuery.select(source(route.page), filter, favourites,
                    route.page == Page.RECENT && sort == ArmoryQuery.Sort.NAME ? ArmoryQuery.Sort.RECENT : sort,
                    descending, route.index, pageSize);
            entries = page.entries();
            current = page.page();
            pages = page.pageCount();
            total = page.total();
            route = new Route(route.page, route.entry, current);
        }
        renderEntries(resultsInner, entries);
        renderPager(main, current, pages, total);
    }

    private void renderRail(Element parent) {
        Element rail = panel(parent, "ua-rail");
        Element head = node(rail, "div", "panel-header", "");
        node(head, "span", "ua-panel-title", "筛选");
        Element body = panelBody(rail);
        Element title = node(body, "div", "ua-rail-head", "");
        node(title, "strong", "", route.page.title);
        node(title, "span", "ua-anno", "当前页 " + source(route.page).size() + " 件");

        List<ArmoryEntry> all = source(route.page);
        CompoundTag snapshot = ArmoryClientState.snapshot();
        boolean remoteCounts = ArmoryClientState.position() != null && snapshot.contains("KindCounts");
        CompoundTag kindCounts = snapshot.getCompound("KindCounts");
        CompoundTag typeCounts = snapshot.getCompound("TypeCounts");
        Element tree = node(body, "div", "ua-tree", "");
        for (ArmoryItemIdentity.Kind kind : List.of(ArmoryItemIdentity.Kind.GUN,
                ArmoryItemIdentity.Kind.AMMO, ArmoryItemIdentity.Kind.ATTACHMENT, ArmoryItemIdentity.Kind.PERK,
                ArmoryItemIdentity.Kind.OTHER)) {
            long count = remoteCounts ? kindCounts.getInt(kind.name())
                    : all.stream().filter(entry -> entry.kind() == kind).count();
            if (count == 0 && kind == ArmoryItemIdentity.Kind.OTHER) {
                continue;
            }
            boolean active = filter.kinds().size() == 1 && filter.kinds().contains(kind);
            treeItem(tree, kindLabel(kind), String.valueOf(count), active, () -> switchKind(kind));
            if (active) {
                Map<String, Long> types = new LinkedHashMap<>();
                for (ArmoryEntry entry : all) {
                    if (entry.kind() != kind) {
                        continue;
                    }
                    String raw = kind == ArmoryItemIdentity.Kind.AMMO ? entry.ammoId() : entry.type();
                    if (raw == null) {
                        raw = "";
                    }
                    types.merge(raw, 1L, Long::sum);
                }
                if (remoteCounts) {
                    for (String raw : typeCounts.getAllKeys()) {
                        types.put(raw, (long) typeCounts.getInt(raw));
                    }
                }
                boolean ammoGroup = kind == ArmoryItemIdentity.Kind.AMMO;
                types.forEach((raw, typeCount) -> {
                    String label = ammoGroup ? (raw.isBlank() ? "未知口径" : ammoLabel(raw))
                            : (raw.isBlank() ? "未知" : typeLabel(raw));
                    boolean typeActive = ammoGroup
                            ? filter.ammoIds().size() == 1 && filter.ammoIds().contains(raw)
                            : filter.types().size() == 1 && filter.types().contains(raw);
                    String key = raw;
                    treeItem(tree, label, String.valueOf(typeCount), typeActive, () -> {
                        filter = ammoGroup
                                ? withFilter(filter.search(), Set.of(kind), Set.of(),
                                key.isBlank() ? Set.of() : Set.of(key), filter.ownership(), filter.favoriteOnly())
                                : withFilter(filter.search(), Set.of(kind),
                                key.isBlank() ? Set.of() : Set.of(key), filter.ownership(), filter.favoriteOnly());
                        resetPage();
                    }, true);
                });
            }
        }
        node(tree, "div", "ua-tree-sep", "");
        if (route.page != Page.FAVORITE) {
            treeItem(tree, "仅收藏", "", filter.favoriteOnly(), () -> {
                filter = withFilter(filter.search(), filter.kinds(), filter.types(),
                        filter.ownership(), !filter.favoriteOnly());
                resetPage();
            });
        }
        treeItem(tree, "最近浏览", "", false, () -> navigate(Page.RECENT));
    }

    private void treeItem(Element parent, String label, String count, boolean active, Runnable action) {
        treeItem(parent, label, count, active, action, false);
    }

    private void treeItem(Element parent, String label, String count, boolean active, Runnable action, boolean child) {
        Element item = node(parent, "div", "ua-tree-item tree-item" + (child ? " ua-tree-child" : "")
                + (active ? " active" : ""), "");
        item.setAttribute("tabindex", "0");
        node(item, "span", "", label);
        if (!count.isEmpty()) {
            node(item, "span", "ua-tree-count", count);
        }
        item.addEventListener("click", event -> action.run());
    }

    private String kindLabel(ArmoryItemIdentity.Kind kind) {
        return switch (kind) {
            case GUN -> "枪械";
            case AMMO -> "弹药";
            case ATTACHMENT -> "零散配件";
            case PERK -> "武器模组";
            case OTHER -> "其他";
        };
    }

    private void renderSubtabs(Element parent) {
        Element tabs = node(parent, "div", "ua-subtabs", "");
        subtab(tabs, "图鉴", Page.CATALOGUE);
        subtab(tabs, "收藏夹", Page.FAVORITE);
        subtab(tabs, "最近浏览", Page.RECENT);
        subtab(tabs, "改枪码导入", Page.IMPORT);
    }

    private void subtab(Element parent, String label, Page page) {
        Element tab = node(parent, "button", "tab" + (route.page == page ? " active" : ""), label);
        tab.setAttribute("type", "button");
        tab.addEventListener("click", event -> switchTab(page));
    }

    private void renderToolbar(Element parent) {
        Element bar = node(parent, "div", "ua-browse-toolbar", "");
        if (selectMode) {
            renderBatchBar(bar);
            return;
        }

        Element row1 = node(bar, "div", "ua-toolbar-row", "");
        Element search = node(row1, "input", "form-input ua-search", "");
        search.setAttribute("type", "text");
        search.setAttribute("placeholder", "搜索名称 / 改码 / 类型");
        search.setValue(filter.search());
        search.addEventListener("change", event -> {
            filter = withFilter(search.getValue(), filter.kinds(), filter.types(),
                    filter.ownership(), filter.favoriteOnly());
            resetPage();
        });

        Element ownership = node(row1, "select", "form-select ua-ownership", "");
        option(ownership, "ANY", "全部状态");
        option(ownership, "COLLECTED", "已收集");
        option(ownership, "MISSING", "未收集");
        ownership.setValue(filter.ownership().name());
        ownership.addEventListener("change", event -> {
            filter = withFilter(filter.search(), filter.kinds(), filter.types(),
                    ArmoryQuery.Ownership.valueOf(ownership.getValue()), filter.favoriteOnly());
            resetPage();
        });

        if (route.page != Page.FAVORITE) {
            Element favoriteToggle = button(row1, "仅收藏", () -> {
                filter = withFilter(filter.search(), filter.kinds(), filter.types(),
                        filter.ownership(), !filter.favoriteOnly());
                resetPage();
            });
            if (filter.favoriteOnly()) {
                favoriteToggle.setAttribute("class", "button button-normal button-small active");
            }
        }
        if (!filter.attachmentId().isBlank()) {
            button(row1, "仅适配枪械 ×", () -> {
                filter = filter.withAttachmentId("");
                attachmentFilterLabel = "";
                resetPage();
            });
        }
        button(row1, "清除筛选", () -> {
            filter = resetFilter();
            attachmentFilterLabel = "";
            resetPage();
        });
        button(row1, filterOpen ? "收起高级筛选" : "高级筛选", () -> {
            filterOpen = !filterOpen;
            renderPage();
        });
        if (route.page == Page.INVENTORY) {
            Element deposit = button(row1, "背包存入", this::openDepositDialog);
            deposit.setAttribute("class", "button button-normal button-small ua-primary");
        }
        button(row1, "多选", () -> {
            selectMode = true;
            selectedKeys.clear();
            renderPage();
        });

        Element row2 = node(bar, "div", "ua-toolbar-row", "");
        node(row2, "span", "ua-toolbar-label", "视图");
        Element segmented = node(row2, "div", "segmented ua-segmented", "");
        for (View mode : List.of(View.GRID, View.LIST, View.TABLE, View.COMPACT)) {
            Element seg = node(segmented, "button", "segmented-item" + (view == mode ? " active" : ""), viewLabel(mode));
            seg.setAttribute("type", "button");
            seg.addEventListener("click", event -> {
                view = mode;
                renderPage();
            });
        }

        node(row2, "span", "ua-toolbar-label", "分组");
        Element toggle = node(row2, "span", "checkbox" + (grouped ? " on" : ""), "");
        toggle.setAttribute("tabindex", "0");
        toggle.addEventListener("click", event -> {
            grouped = !grouped;
            renderPage();
        });
        Element basis = node(row2, "select", "form-select ua-group-basis", "");
        for (GroupBy by : GroupBy.values()) {
            option(basis, by.name(), by.label);
        }
        basis.setValue(groupBy.name());
        if (!grouped) {
            basis.setAttribute("style", "opacity:.45");
        }
        basis.addEventListener("change", event -> {
            groupBy = GroupBy.valueOf(basis.getValue());
            renderPage();
        });
        node(row2, "span", "ua-toolbar-label", grouped ? "分组开启" : "平铺全部");

        Element row3 = node(bar, "div", "ua-toolbar-row", "");
        node(row3, "span", "ua-toolbar-label", "排序");
        Element sortSelect = node(row3, "select", "form-select ua-sort", "");
        for (ArmoryQuery.Sort value : ArmoryQuery.Sort.values()) {
            option(sortSelect, value.name(), sortLabel(value));
        }
        sortSelect.setValue(sort.name());
        sortSelect.addEventListener("change", event -> {
            sort = ArmoryQuery.Sort.valueOf(sortSelect.getValue());
            resetPage();
        });
        button(row3, descending ? "降序" : "升序", () -> {
            descending = !descending;
            resetPage();
        });

        if (filterOpen) {
            renderFilterPanel(bar);
        }
    }

    private void renderBatchBar(Element bar) {
        Element batch = node(bar, "div", "ua-batch-bar", "");
        node(batch, "span", "ua-batch-count", "已选 " + selectedKeys.size() + " 件");
        List<ArmoryEntry> entries = source(route.page);
        button(batch, "全选当前页", () -> {
            for (ArmoryEntry entry : entries) {
                selectedKeys.add(entry.key());
            }
            renderPage();
        });
        button(batch, "加入收藏", () -> {
            for (ArmoryEntry entry : entries) {
                if (selectedKeys.contains(entry.key()) && Favorites.global().supports(entry.stack())) {
                    Favorites.global().addFavorite(entry.stack());
                }
            }
            renderPage();
        });
        button(batch, "取消收藏", () -> {
            for (ArmoryEntry entry : entries) {
                if (selectedKeys.contains(entry.key()) && Favorites.global().supports(entry.stack())) {
                    Favorites.global().removeFavorite(entry.stack());
                }
            }
            renderPage();
        });
        button(batch, "移出库存", () -> {
            for (ArmoryEntry entry : entries) {
                if (selectedKeys.contains(entry.key()) && owns(entry)) {
                    withdraw(entry, 1);
                }
            }
            selectedKeys.clear();
            renderPage();
        });
        button(batch, "清空选择", () -> {
            selectedKeys.clear();
            renderPage();
        });
        button(batch, "退出多选", () -> {
            selectMode = false;
            selectedKeys.clear();
            renderPage();
        });
    }

    private void renderFilterPanel(Element bar) {
        Element panel = node(bar, "div", "card ua-filter-panel", "");
        filterSelect(panel, "配件状态", "f-attachments",
                new String[]{"ANY", "BARE", "MODIFIED"},
                new String[]{"全部", "裸枪", "已改装"}, filter.attachments().name());
        filterSelect(panel, "锁定状态", "f-locked",
                new String[]{"ANY", "NO", "YES"},
                new String[]{"不限", "未锁定", "已锁定"}, filter.locked().name());
        filterInput(panel, "口径 ID", "f-ammo", String.join(",", filter.ammoIds()));
        filterInput(panel, "来源模组", "f-namespace", String.join(",", filter.namespaces()));
        filterRangeRow(panel, "数量", "f-q", quantityValue(filter.minimumQuantity()),
                filter.maximumQuantity() == null ? "" : filter.maximumQuantity().toString());
        filterRangeRow(panel, "伤害", "f-dmg", rangeValue(filter.damage().minimum()),
                rangeValue(filter.damage().maximum()));
        filterRangeRow(panel, "射速", "f-rpm", rangeValue(filter.rpm().minimum()),
                rangeValue(filter.rpm().maximum()));
        filterRangeRow(panel, "重量", "f-weight", rangeValue(filter.weight().minimum()),
                rangeValue(filter.weight().maximum()));
        Element actions = node(panel, "div", "ua-filter-actions", "");
        button(actions, "应用筛选", () -> {
            filter = new ArmoryQuery.Filter(filter.search(), filter.kinds(), filter.types(),
                    values("f-namespace"), values("f-ammo"), filter.ownership(),
                    ArmoryQuery.Attachments.valueOf(value("f-attachments")),
                    ArmoryQuery.Toggle.valueOf(value("f-locked")), filter.favoriteOnly(),
                    integer("f-q-min", BigInteger.ZERO), integerOrNull("f-q-max"),
                    range("f-dmg"), range("f-rpm"), range("f-weight"), filter.attachmentId());
            filterOpen = false;
            resetPage();
        });
        button(actions, "重置", () -> {
            filter = resetFilter();
            attachmentFilterLabel = "";
            filterOpen = false;
            resetPage();
        });
    }

    private Element filterSelect(Element panel, String label, String id, String[] values, String[] labels, String current) {
        Element control = filterRow(panel, label);
        Element select = node(control, "select", "form-select", "");
        select.setAttribute("id", id);
        for (int i = 0; i < values.length; i++) {
            option(select, values[i], labels[i]);
        }
        select.setValue(current);
        return select;
    }

    private void filterInput(Element panel, String label, String id, String current) {
        Element control = filterRow(panel, label);
        Element input = node(control, "input", "form-input", "");
        input.setAttribute("type", "text");
        input.setAttribute("id", id);
        input.setValue(current == null ? "" : current);
    }

    private void filterRangeRow(Element panel, String label, String prefix, String minimum, String maximum) {
        Element control = filterRow(panel, label);
        Element low = node(control, "input", "form-input", "");
        low.setAttribute("type", "text");
        low.setAttribute("id", prefix + "-min");
        low.setValue(minimum);
        node(control, "span", "ua-filter-label", "-");
        Element high = node(control, "input", "form-input", "");
        high.setAttribute("type", "text");
        high.setAttribute("id", prefix + "-max");
        high.setValue(maximum);
    }

    private Element filterRow(Element panel, String label) {
        Element row = node(panel, "div", "ua-filter-row", "");
        node(row, "span", "ua-filter-label", label);
        return node(row, "div", "ua-filter-control", "");
    }

    private String quantityValue(BigInteger value) {
        return value == null || value.signum() == 0 ? "" : value.toString();
    }

    private String rangeValue(double value) {
        return Double.isInfinite(value) ? "" : format(value);
    }

    private BigInteger integerOrNull(String id) {
        String raw = value(id);
        return raw.isEmpty() ? null : new BigInteger(raw);
    }

    private String viewLabel(View mode) {
        return switch (mode) {
            case GRID, PREVIEW -> "网格";
            case LIST -> "列表";
            case TABLE -> "表格";
            case COMPACT -> "紧凑";
        };
    }

    private String sortLabel(ArmoryQuery.Sort value) {
        return switch (value) {
            case NAME -> "名称";
            case ID -> "资源 ID";
            case QUANTITY -> "库存数量";
            case ATTACHMENTS -> "配件数";
            case DAMAGE -> "伤害";
            case RPM -> "射速";
            case WEIGHT -> "重量";
            case RECENT -> "最近浏览";
        };
    }

    private void renderEntries(Element parent, List<ArmoryEntry> entries) {
        if (entries.isEmpty()) {
            boolean hasAnyInventory = ArmoryClientState.position() != null
                    && ArmoryClientState.snapshot().getInt("EntryCount") > 0;
            if (filter.equals(resetFilter())) {
                switch (route.page) {
                    case INVENTORY -> {
                        if (hasAnyInventory) {
                            emptyState(parent, "当前分类没有军备", "切换到其他分类，或查看全部库存",
                                    "查看全部库存", () -> {
                                        filter = ArmoryQuery.Filter.all();
                                        resetPage();
                                    });
                        } else {
                            emptyState(parent, "库存还没有军备", "从玩家背包存入，或去图鉴添置",
                                    "背包存入", this::openDepositDialog);
                        }
                    }
                    case FAVORITE -> emptyState(parent, "收藏夹为空", "在任意枪械上按右键选择“收藏配置”",
                            "浏览图鉴", () -> navigate(Page.CATALOGUE));
                    case RECENT -> emptyState(parent, "暂无浏览记录", "打开过的枪械会出现在这里",
                            "浏览图鉴", () -> navigate(Page.CATALOGUE));
                    default -> {
                        if (hasAnyInventory) {
                            emptyState(parent, "当前分类没有军备", "切换分类或清除筛选后重试",
                                    "查看全部", () -> {
                                        filter = ArmoryQuery.Filter.all();
                                        resetPage();
                                    });
                        } else {
                            emptyState(parent, "这里还没有军备", "去图鉴添置，或从背包存入",
                                    "打开图鉴", () -> navigate(Page.CATALOGUE));
                        }
                    }
                }
            } else {
                emptyState(parent, "没有匹配项", "调整搜索或筛选条件后重试", "清除筛选", () -> {
                    filter = resetFilter();
                    attachmentFilterLabel = "";
                    resetPage();
                });
            }
            return;
        }
        if (view == View.TABLE) {
            renderTable(parent, entries);
            return;
        }
        if (!grouped) {
            renderGrid(parent, entries);
            return;
        }
        Map<String, List<ArmoryEntry>> groups = new LinkedHashMap<>();
        for (ArmoryEntry entry : entries) {
            groups.computeIfAbsent(groupLabel(entry), key -> new ArrayList<>()).add(entry);
        }
        for (Map.Entry<String, List<ArmoryEntry>> group : groups.entrySet()) {
            Element section = node(parent, "section", "ua-group", "");
            Element head = node(section, "div", "ua-group-head", "");
            node(head, "span", "", group.getKey());
            node(head, "span", "ua-group-count", group.getValue().size() + " 件");
            node(head, "span", "ua-group-spacer", "");
            Element control = button(head, collapsedGroups.contains(group.getKey()) ? "展开" : "折叠", () -> {
                if (!collapsedGroups.remove(group.getKey())) {
                    collapsedGroups.add(group.getKey());
                }
                renderPage();
            });
            control.setAttribute("class", "ua-group-toggle");
            if (!collapsedGroups.contains(group.getKey())) {
                renderGrid(section, group.getValue());
            }
        }
    }

    private void renderGrid(Element parent, List<ArmoryEntry> entries) {
        if (view == View.LIST) {
            Element list = node(parent, "div", "ua-list list-group", "");
            for (ArmoryEntry entry : entries) {
                listRow(list, entry);
            }
            return;
        }
        Map<ArmoryItemIdentity.Kind, List<ArmoryEntry>> byKind = new LinkedHashMap<>();
        for (ArmoryEntry entry : entries) {
            byKind.computeIfAbsent(entry.kind(), key -> new ArrayList<>()).add(entry);
        }
        if (byKind.size() <= 1) {
            ArmoryItemIdentity.Kind kind = byKind.isEmpty() ? ArmoryItemIdentity.Kind.OTHER : byKind.keySet().iterator().next();
            renderKindGrid(parent, kind, entries, view == View.COMPACT);
            return;
        }
        for (ArmoryItemIdentity.Kind kind : List.of(ArmoryItemIdentity.Kind.GUN,
                ArmoryItemIdentity.Kind.AMMO, ArmoryItemIdentity.Kind.ATTACHMENT, ArmoryItemIdentity.Kind.PERK,
                ArmoryItemIdentity.Kind.OTHER)) {
            List<ArmoryEntry> kindEntries = byKind.get(kind);
            if (kindEntries == null || kindEntries.isEmpty()) {
                continue;
            }
            Element section = node(parent, "section", "ua-kind-section", "");
            Element head = node(section, "div", "ua-kind-head", "");
            node(head, "span", "ua-kind-title", kindLabel(kind));
            node(head, "span", "ua-group-count", kindEntries.size() + " 件");
            node(head, "span", "ua-group-spacer", "");
            renderKindGrid(section, kind, kindEntries, view == View.COMPACT);
        }
    }

    private void renderKindGrid(Element parent, ArmoryItemIdentity.Kind kind, List<ArmoryEntry> entries, boolean compact) {
        String classes;
        if (kind == ArmoryItemIdentity.Kind.GUN) {
            classes = compact ? "ua-gun-grid ua-gun-grid-compact" : "ua-gun-grid";
        } else {
            classes = compact ? "ua-mini-grid ua-mini-grid-compact" : "ua-mini-grid";
        }
        Element grid = node(parent, "div", classes, "");
        for (ArmoryEntry entry : entries) {
            itemCard(grid, entry, false, compact);
        }
    }

    private void listRow(Element parent, ArmoryEntry entry) {
        Element row = node(parent, "div", "ua-list-row list-group-item"
                + (selectedKeys.contains(entry.key()) ? " selected" : ""), "");
        row.setAttribute("tabindex", "0");
        Element preview = preview(row, entry.stack());
        preview.setAttribute("class", "ua-card-preview");
        Element main = node(row, "div", "ua-list-main", "");
        node(main, "span", "ua-card-name", entry.name());
        node(main, "span", "ua-card-meta", typeLabel(entry) + " · " + shortCode(entry)
                + (entry.kind() == ArmoryItemIdentity.Kind.GUN ? " · 配件 " + entry.attachmentCount() : ""));
        Element stats = node(row, "div", "ua-list-stats", "");
        node(stats, "span", "", "x" + entry.quantity());
        node(stats, "span", "", originLabel(entry));
        node(stats, "span", "ua-anno", "详情 >");
        bindEntry(row, entry);
    }

    private void renderTable(Element parent, List<ArmoryEntry> entries) {
        Element wrap = node(parent, "div", "table-wrap", "");
        Element table = node(wrap, "table", "table", "");
        Element head = node(table, "thead", "", "");
        Element headRow = node(head, "tr", "", "");
        for (String label : List.of("名称", "类型", "改码", "配件", "数量", "来源")) {
            node(headRow, "th", "", label);
        }
        Element body = node(table, "tbody", "", "");
        for (ArmoryEntry entry : entries) {
            Element row = node(body, "tr", selectedKeys.contains(entry.key()) ? "selected" : "", "");
            Element name = node(row, "td", entry.kind() == ArmoryItemIdentity.Kind.GUN ? "ua-table-name" : "", "");
            if (entry.kind() == ArmoryItemIdentity.Kind.GUN) {
                var icon = GunShowElement.icon(document, entry.stack(), "");
                icon.setAttribute("class", "ua-small-gun");
                name.append(icon);
            }
            node(name, "span", "", entry.name());
            node(row, "td", "", typeLabel(entry));
            node(row, "td", "", shortCode(entry));
            node(row, "td", "", entry.kind() == ArmoryItemIdentity.Kind.GUN
                    ? String.valueOf(entry.attachmentCount()) : "--");
            node(row, "td", "", "x" + entry.quantity());
            node(row, "td", "", originLabel(entry));
            row.addEventListener("click", event -> activateEntry(entry));
            row.addEventListener("contextmenu", event -> {
                event.preventDefault();
                event.stopPropagation();
                Position position = event instanceof MouseEvent mouse
                        ? new Position(mouse.clientX, mouse.clientY) : Position.ZERO;
                contextMenu(entry, position);
            });
        }
    }

    private String groupLabel(ArmoryEntry entry) {
        return switch (groupBy) {
            case TYPE -> typeLabel(entry);
            case AMMO -> entry.ammoId().isBlank() ? "无口径" : ammoLabel(entry.ammoId());
            case NAMESPACE -> entry.namespace().isBlank() ? "未知来源" : entry.namespace();
            case FAVORITE -> Favorites.global().containsFavorite(entry.stack()) ? "已收藏" : "未收藏";
            case ORIGIN -> originLabel(entry);
        };
    }

    private void renderPager(Element parent, int current, int pages, int total) {
        Element pager = node(parent, "div", "ua-pager", "");
        node(pager, "span", "", "第 " + (current + 1) + " / " + pages + " 页 · " + total + " 件匹配");
        Element pagination = node(pager, "div", "pagination ua-pager-actions", "");
        pageButton(pagination, "‹", () -> changePage(-1)).setDisabled(current <= 0);
        for (int page : pageWindow(current, pages)) {
            if (page < 0) {
                node(pagination, "span", "ua-page-ellipsis", "…");
                continue;
            }
            Element control = pageButton(pagination, String.valueOf(page + 1), () -> changePageTo(page));
            if (page == current) {
                control.setAttribute("class", "page-button active");
            }
        }
        pageButton(pagination, "›", () -> changePage(1)).setDisabled(current + 1 >= pages);
    }

    private List<Integer> pageWindow(int current, int pages) {
        if (pages <= 7) {
            List<Integer> all = new ArrayList<>();
            for (int page = 0; page < pages; page++) {
                all.add(page);
            }
            return all;
        }
        List<Integer> result = new ArrayList<>();
        if (current <= 2) {
            for (int page = 0; page <= 3; page++) {
                result.add(page);
            }
            result.add(-1);
            result.add(pages - 1);
        } else if (current >= pages - 3) {
            result.add(0);
            result.add(-1);
            for (int page = pages - 4; page < pages; page++) {
                result.add(page);
            }
        } else {
            result.add(0);
            result.add(-1);
            result.add(current - 1);
            result.add(current);
            result.add(current + 1);
            result.add(-1);
            result.add(pages - 1);
        }
        return result;
    }

    private Element pageButton(Element parent, String label, Runnable action) {
        Element button = node(parent, "button", "page-button", label);
        button.setAttribute("type", "button");
        button.addEventListener("click", event -> {
            if (!button.isDisabled()) {
                action.run();
            }
        });
        return button;
    }

    // ------------------------------------------------------------------
    // Detail
    // ------------------------------------------------------------------

    private void renderDetails(Element content, ArmoryEntry entry) {
        if (entry == null || entry.kind() != ArmoryItemIdentity.Kind.GUN) {
            Element root = node(content, "div", "ua-detail-empty", "");
            emptyState(root, "该条目没有枪械详情页",
                    "配件和弹药请使用左键操作菜单或右键快捷菜单，查看兼容枪械或制作入口。",
                    "返回图鉴", () -> navigate(Page.CATALOGUE));
            return;
        }
        boolean superbWarfare = ArmoryItemIdentity.isSuperbWarfareGun(entry.stack());
        boolean editing = detailTab == 1;
        ItemStack display = editing && draft != null ? draft : previewStack;
        ArmoryEntry shown = display == null ? entry : new ArmoryEntry(ArmoryItemIdentity.key(display),
                display, BigInteger.ZERO, List.of(), ArmoryEntry.Origin.IMPORT, -1);
        Element root = node(content, "div", editing ? "ua-workspace editing" : "ua-workspace", "");
        Element stage = node(root, "div", "ua-stage", "");
        Element title = node(stage, "div", "ua-toolbar-row", "");
        node(title, "strong", "ua-stage-name", shown.name());
        node(title, "span", "ua-anno", originLabel(entry) + (owns(entry) ? " ×" + entry.quantity() : ""));
        preview(stage, shown.stack()).setAttribute("class", "ua-hero-preview ua-stage-model"
                + (ArmoryItemIdentity.isSuperbWarfareGun(shown.stack()) ? " ua-sbw-frame" : ""));
        AttachmentWorkspace workspace = AttachmentWorkspace.of(shown.stack());
        attachmentSlot = Math.max(0, Math.min(attachmentSlot, workspace.slots().size() - 1));
        renderSlots(stage, workspace);
        if (editing) {
            comparison = node(stage, "div", "ua-compare", "");
            compareStats(entry, shown.stack(), null);
            Element editor = node(root, "div", "ua-workbench", "");
            Element bar = node(editor, "div", "ua-toolbar-row", "");
            node(bar, "strong", "ua-stage-name", sandbox ? "自由预览 · 仅本地" : draft != null ? "预装中 · 未提交" : "配件管理");
            button(bar, sandbox ? "退出预览" : "自由预览", () -> {
                if (equipmentPending) return;
                if (!sandbox) {
                    savedDraft = draft;
                    draft = shown.stack().copy();
                } else {
                    draft = savedDraft;
                    savedDraft = null;
                }
                sandbox = !sandbox;
                renderPage();
            });
            if (draft != null) button(bar, "重置预装", () -> {
                draft = null;
                previewStack = null;
                sandbox = false;
                renderPage();
            });
            button(bar, "导出改枪码", () -> copyCode(shown));
            if (sandbox || draft != null) {
                button(bar, "取消预装", () -> { draft = null; sandbox = false; savedDraft = null; renderPage(); });
                button(bar, "应用预装", () -> {
                    CompoundTag op = new CompoundTag();
                    op.putString("Code", GunTemplateCodecs.share().exportCode(shown.stack(), entry.name()));
                    submitEquipment("apply-code", entry, op);
                }).setDisabled(equipmentPending || !owns(entry) || sandbox);
            }
            button(bar, Favorites.global().containsFavorite(shown.stack()) ? "取消收藏配置" : "收藏配置", () -> toggleFavorite(shown));
            button(bar, "完成", this::finishEditor).setDisabled(draft != null || sandbox || equipmentPending);
            attachmentEditor(editor, entry, shown.stack(), workspace);
            return;
        }
        Element actions = node(stage, "div", "ua-toolbar-row ua-stage-actions", "");
        button(actions, "配件管理", () -> editSlot(0)).setAttribute("class", "button ua-primary");
        if (owns(entry)) {
            button(actions, previewStack == null ? "放入背包" : "放入背包（原枪械）",
                    () -> withdraw(entry, 1)).setDisabled(equipmentPending);
        }
        button(actions, Favorites.global().containsFavorite(shown.stack()) ? "取消收藏" : "收藏",
                () -> toggleFavorite(shown));
        button(actions, "添置同款", () -> openCraftDialog(entry, previewStack));
        Element side = node(root, "div", "ua-overview ua-detail-right", "");
        node(side, "strong", "ua-stage-name", "配置概览");
        node(side, "div", "ua-anno", typeLabel(entry) + " · " + entry.namespace() + " · " + shown.attachmentCount() + " 件配件");
        renderStats(stage, shown);
        renderAmmo(side, entry, shown);
        button(side, showCodes ? "收起配置码" : "配置码与导入", () -> {
            showCodes = !showCodes;
            renderPage();
        });
        if (showCodes) renderCode(side, entry, shown);
    }

    private boolean showCodes = true;

    private void compareStats(ArmoryEntry entry, ItemStack shown, ItemStack hovered) {
        comparison.setInnerHTML("");
        WorkspaceStats base = new WorkspaceStats(hovered == null ? entry.stack() : shown, entry.gunData());
        WorkspaceStats after = new WorkspaceStats(hovered == null ? shown : hovered, entry.gunData());
        node(comparison, "strong", "ua-anno", hovered != null ? "悬停对比 · 相对当前配置" : draft == null ? "当前配置" : "预装对比 · 相对原配置");
        for (WorkspaceStats.Metric key : WorkspaceStats.Metric.values()) {
            double a = base.get(key), b = after.get(key);
            if (!Double.isFinite(a) || !Double.isFinite(b)) continue;
            double diff = after.change(base, key);
            double scale = Math.max(key.scale, Math.max(a, b));
            String tone = diff == 0 ? "" : (diff < 0) == key.lowerBetter ? " good" : " bad";
            Element line = node(comparison, "div", "ua-compare-row", "");
            node(line, "span", "ua-compare-key", key.label);
            node(line, "span", "ua-compare-value", statNumber(b));
            Element track = node(line, "div", "ua-compare-track", "");
            double start = Math.max(0, Math.min(a, b)) / scale * 100;
            node(track, "div", "ua-compare-base", "").setAttribute("style", "width:" + start + "%");
            if (diff != 0) {
                double width = Math.max(1, Math.abs(diff) / scale * 100);
                node(track, "div", "ua-compare-offset" + tone, "").setAttribute("style",
                        "left:" + Math.min(100 - width, start) + "%;width:" + width + "%");
            }
            node(line, "span", "ua-compare-value" + tone, diff == 0 ? "" : (diff > 0 ? "+" : "") + statNumber(diff));
        }
        renderFeatureTags(entry, hovered == null ? shown : hovered);
    }

    private void renderFeatureTags(ArmoryEntry entry, ItemStack displayed) {
        GunEntry model = new GunEntry(0, displayed);
        Element section = node(comparison, "div", "ua-features", "");
        node(section, "strong", "ua-anno", "配置特性");
        Element tags = node(section, "div", "ua-feature-tags", "");
        node(tags, "span", "ua-feature-tag", typeLabel(entry));
        boolean hasParts = false;
        if (ArmoryItemIdentity.isSuperbWarfareGun(displayed) || com.sighs.universalarmory.armory.TaczPerks.installed(displayed)) {
            for (var slot : AttachmentWorkspace.of(displayed).slots()) {
                if (slot instanceof AttachmentWorkspace.Leveled perk && perk.pick() != null) {
                    var tag = node(tags, "span", "ua-feature-tag part", perk.summary());
                    hoverHint(tag, PerkEditor.tooltip(perk.pick().stack()));
                    hasParts = true;
                }
                if (slot instanceof AttachmentWorkspace.Variant v && v.selected() != 0) {
                    node(tags, "span", "ua-feature-tag part", v.label());
                    hasParts = true;
                }
            }
        }
        for (AttachmentType type : model.getSupportedSlotTypes()) {
            GunEntry.SlotInfo slot = model.getSlot(type);
            if (isEmptySlot(slot)) continue;
            hasParts = true;
            String label = type == AttachmentType.EXTENDED_MAG ? "扩容弹匣" : attachmentName(slot.getEffectiveId());
            node(tags, "span", "ua-feature-tag part", label);
        }
        if (!hasParts) node(tags, "span", "ua-feature-tag", "基础配置");
    }

    private String statNumber(double value) {
        return java.math.BigDecimal.valueOf(Math.round(value * 1000) / 1000.0).stripTrailingZeros().toPlainString();
    }

    private ItemStack simulate(ItemStack shown, AttachmentType type, ItemStack item, boolean remove) {
        ItemStack next = shown.copy();
        IGun api = IGun.getIGunOrNull(next);
        api.unloadAttachment(next, type);
        if (!remove) api.installAttachment(next, item.copy());
        return next;
    }

    private void pinPreview(ArmoryEntry entry, ItemStack next) {
        closeEquipmentDialog();
        draft = !sandbox && ArmoryItemIdentity.key(next).equals(entry.key()) ? null : next;
        renderPage();
    }

    private void offerPreview(ArmoryEntry entry, ItemStack next, String reason) {
        closeEquipmentDialog();
        equipmentDialog = DialogWindow.open(document, DialogWindow.Options.of("预装配件", 412, 146, true), null);
        equipmentDialog.window().setAttribute("class", equipmentDialog.window().getAttribute("class") + " ua-equipment-dialog ua-preview-dialog");
        Element body = equipmentDialog.content();
        node(body, "p", "ua-dialog-hint", reason + "。预装只保留本地预览，可导出或收藏，不会写入库存。");
        Element actions = node(body, "div", "ua-dialog-footer-actions", "");
        button(actions, "预装", () -> pinPreview(entry, next));
        button(actions, "取消", this::closeEquipmentDialog);
    }

    private void editSlot(int index) {
        if (detailTab == 0 && previewStack != null) draft = previewStack.copy();
        attachmentSearch = "";
        attachmentSlot = index;
        detailTab = 1;
        renderPage();
    }

    private void finishEditor() {
        if (equipmentPending) return;
        if (sandbox || draft != null) {
            message("请先退出自由预览或重置预装，预览不会写入库存。");
            return;
        }
        detailTab = 0;
        renderPage();
    }

    private void renderStats(Element parent, ArmoryEntry shown) {
        GunData data = shown.gunData();
        if (ArmoryItemIdentity.isSuperbWarfareGun(shown.stack())) {
            WorkspaceStats stats = new WorkspaceStats(shown.stack(), null);
            if (!Double.isFinite(stats.get(WorkspaceStats.Metric.DAMAGE))) {
                node(parent, "p", "ua-muted", "SBW 数据资源尚未就绪；暂不显示未验证的属性数值。");
                return;
            }
            Element bars = node(parent, "div", "ua-statbars", "");
            for (var metric : WorkspaceStats.Metric.values()) {
                double value = stats.get(metric);
                if (Double.isFinite(value)) statBar(bars, metric.label, statNumber(value), value / metric.scale, "");
            }
            return;
        }
        if (data == null) {
            node(parent, "p", "ua-muted", "无法读取该枪械的数据文件；仍可查看槽位与改枪码。");
            return;
        }
        double damage = data.getBulletData() == null ? 0 : data.getBulletData().getDamageAmount();
        var stats = new WorkspaceStats(shown.stack(), data);
        double damageWith = stats.get(WorkspaceStats.Metric.DAMAGE);
        int rpm = (int)stats.get(WorkspaceStats.Metric.RPM);
        int magazine = com.tacz.guns.util.AttachmentDataUtils.getAmmoCountWithAttachment(shown.stack(), data);
        float weight = data.getWeight();
        double weightWith = com.tacz.guns.util.AttachmentDataUtils.getWightWithAttachment(shown.stack(), data);
        Element bars = node(parent, "div", "ua-statbars", "");
        statBar(bars, "伤害", format(damageWith), damageWith / 100.0, delta(damageWith - damage));
        statBar(bars, "射速", String.valueOf(rpm), rpm / 1200.0, "");
        statBar(bars, "弹匣", String.valueOf(magazine), magazine / 60.0, "");
        statBar(bars, "重量", format(weightWith), weightWith / 15.0, delta(weightWith - weight));
        statBar(bars, "瞄准", String.valueOf(data.getAimTime()), Math.min(1, data.getAimTime() / 2.0), "");
        Element kv = node(parent, "div", "ua-statbar", "");
        node(kv, "span", "ua-statbar-label", "口径");
        node(kv, "span", "ua-statbar-value", shown.ammoId().isBlank() ? "--" : ammoLabel(shown.ammoId()));
    }

    private void statBar(Element parent, String label, String value, double ratio, String delta) {
        Element row = node(parent, "div", "ua-statbar", "");
        node(row, "span", "ua-statbar-label", label);
        node(row, "span", "ua-statbar-value", value);
        Element bar = node(row, "div", "progress ua-stat-bar", "");
        bar.setAttribute("style", "--value:" + Math.round(Math.max(0, Math.min(1, ratio)) * 100) + "%");
        Element deltaElement = node(row, "span", "ua-statbar-delta", delta);
        if (delta.startsWith("-")) {
            deltaElement.setAttribute("class", "ua-statbar-delta negative");
        }
    }

    private String format(double value) {
        return Math.abs(value - Math.rint(value)) < 0.05
                ? String.valueOf((int) Math.rint(value)) : String.format(Locale.ROOT, "%.1f", value);
    }

    private String delta(double value) {
        if (Math.abs(value) < 0.05) {
            return "";
        }
        return (value > 0 ? "+" : "") + format(value);
    }

    private void hoverHint(Element target, String text) {
        target.setAttribute("title", text);
        target.addEventListener("mouseenter", event -> element("status-hint").setTextContent(text));
        target.addEventListener("mouseleave", event -> element("status-hint").setTextContent("Esc 返回"));
    }

    private void renderSlots(Element parent, AttachmentWorkspace workspace) {
        Element grid = node(parent, "div", "ua-equipped", "");
        for (int index = 0; index < workspace.slots().size(); index++) {
            var slot = workspace.slots().get(index);
            int slotIndex = index;
            Element row = node(grid, "div", "ua-equipped-slot" + (detailTab == 1 && index == attachmentSlot ? " active" : ""), "");
            String current;
            if (slot instanceof AttachmentWorkspace.Leveled perk) {
                current = perk.summary();
                if (perk.pick() == null) node(row, "span", "ua-empty-plus", "+");
                else preview(row, perk.pick().stack()).setAttribute("class", "ua-equipped-item");
            } else if (slot instanceof AttachmentWorkspace.Variant variant) {
                current = variant.name(variant.selected());
                com.sighs.universalarmory.apricity.element.SbwPartElement.append(document, row, variant,
                        variant.selected(), "ua-equipped-item");
            } else {
                var part = (AttachmentWorkspace.Physical) slot;
                current = part.empty() ? "空槽位" : attachmentName(part.effective());
                if (part.empty()) node(row, "span", "ua-empty-plus", "+");
                else preview(row, attachmentStack(part.effective())).setAttribute("class", "ua-equipped-item");
            }
            node(row, "span", "ua-slot-caption", slot.label());
            hoverHint(row, slot.label() + " · " + current);
            row.addEventListener("click", event -> editSlot(slotIndex));
        }
    }

    private ItemStack attachmentStack(net.minecraft.resources.ResourceLocation id) {
        if (id == null) {
            return ItemStack.EMPTY;
        }
        try {
            return com.tacz.guns.api.item.builder.AttachmentItemBuilder.create().setId(id).build();
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private String attachmentName(net.minecraft.resources.ResourceLocation id) {
        if (id == null) {
            return "-- 空槽位";
        }
        ItemStack stack = attachmentStack(id);
        if (!stack.isEmpty()) {
            String hover = plainName(stack);
            if (readableName(hover)) {
                return hover;
            }
        }
        String localized = PlainText.strip(com.tacz.guns.api.TimelessAPI.getCommonAttachmentIndex(id)
                .map(index -> index.getPojo().getName())
                .map(name -> net.minecraft.network.chat.Component.translatable(name).getString())
                .orElse(""));
        if (readableName(localized)) {
            return localized;
        }
        String path = id.getPath().replace('_', ' ').strip();
        return path.isBlank() ? id.toString() : path;
    }

    private boolean isEmptySlot(GunEntry.SlotInfo slot) {
        return slot == null || slot.getEffectiveId() == null
                || "empty".equals(slot.getEffectiveId().getPath());
    }

    private void renderAmmo(Element parent, ArmoryEntry entry, ArmoryEntry shown) {
        node(parent, "div", "ua-anno", "弹药");
        String ammo = shown.ammoId();
        GunData data = shown.gunData();
        IGun gun = IGun.getIGunOrNull(shown.stack());
        var profile = com.sighs.universalarmory.armory.SbwProfile.read(shown.stack());
        int magazine = data == null ? profile.stats().getOrDefault("MAGAZINE", 0.0).intValue()
                : com.tacz.guns.util.AttachmentDataUtils.getAmmoCountWithAttachment(shown.stack(), data);
        int current = gun == null ? profile.loaded() : gun.getCurrentAmmoCount(shown.stack());
        Element line = node(parent, "div", "ua-ammo-line", "");
        node(line, "span", "ua-card-name", gun == null ? profile.ammo().isEmpty() ? "SBW 特殊补给" : plainName(profile.ammo())
                : ammo.isBlank() ? "未知口径" : ammoLabel(ammo));
        node(line, "span", "ua-anno", current + " / " + magazine);
        node(parent, "div", "ua-anno", ammo.isBlank() ? "" : ammo);
        Element mag = node(parent, "div", "progress ua-mag", "");
        mag.setAttribute("style", "--value:" + (magazine <= 0 ? 0
                : Math.max(0, Math.min(100, current * 100 / magazine))) + "%");
        BigInteger stock = BigInteger.ZERO;
        for (ArmoryEntry candidate : source(Page.HOME)) {
            if (candidate.kind() == ArmoryItemIdentity.Kind.AMMO
                    && java.util.Objects.equals(String.valueOf(candidate.resourceId()), ammo)) {
                stock = stock.add(candidate.quantity());
            }
        }
        Element kv = node(parent, "div", "ua-kv", "");
        node(kv, "span", "", "库存弹药");
        node(kv, "span", "", stock + " 发");
        Element row = node(parent, "div", "ua-toolbar-row", "");
        if (gun == null && ammo.isBlank()) {
            node(row, "span", "ua-anno", "该型号由 SBW 管理补给");
            return;
        }
        button(row, gun == null ? "消耗库存补满" : "补满", () -> submitEquipment("reload", entry, new CompoundTag()))
                .setDisabled(equipmentPending || !owns(entry));
        button(row, "领取 64 发", () -> supplyAmmo(entry))
                .setDisabled(equipmentPending || ArmoryClientState.position() == null);
        button(row, "制作", () -> openCraftDialog(ammoEntry(entry), null));
    }

    private void renderCode(Element parent, ArmoryEntry entry, ArmoryEntry shown) {
        node(parent, "div", "ua-tree-sep", "");
        node(parent, "div", "ua-anno", "改枪码");
        Element code = node(parent, "div", "ua-code", shortCode(shown));
        String exported = GunTemplateCodecs.share().exportCode(shown.stack(), entry.name());
        Element row = node(parent, "div", "ua-toolbar-row", "");
        button(row, "复制", () -> copyCode(shown));
        button(row, "复制完整码", () -> {
            Minecraft.getInstance().keyboardHandler.setClipboard(exported);
            message("完整改枪码已复制。");
        });
        node(parent, "div", "ua-anno", "导入改枪码");
        Element input = node(parent, "textarea", "form-textarea", "");
        input.setValue(detailCodeDraft);
        input.setAttribute("placeholder", "粘贴同型号改枪码");
        input.setAttribute("style", "height:64px;min-height:64px");
        input.addEventListener("input", event -> detailCodeDraft = input.getValue());
        Element actions = node(parent, "div", "ua-toolbar-row", "");
        button(actions, "预览", () -> previewCode(entry, input.getValue()));
        button(actions, "应用到库存", () -> {
            CompoundTag operation = new CompoundTag();
            operation.putString("Code", input.getValue().strip());
            submitEquipment("apply-code", entry, operation);
        }).setDisabled(!owns(entry) || entry.attachmentLocked() || equipmentPending);
    }

    private void renderImport(Element content) {
        Element wrap = node(content, "div", "ua-import", "");
        renderSubtabs(wrap);
        Element grid = node(wrap, "div", "ua-import-grid", "");

        Element left = panel(grid, "ua-import-left");
        panelHead(left, "粘贴改枪码", null, null);
        Element leftBody = panelBody(left);
        node(leftBody, "p", "ua-dialog-hint", "支持单条改枪码。解析只生成预览，不会直接生成物品。");
        Element input = node(leftBody, "textarea", "form-textarea", "");
        input.setAttribute("placeholder", "TaCZ：UAT2 / UAT3 / UAT4，SBW：UAS1 / UAS2");
        input.setValue(importDraft);
        input.addEventListener("input", event -> {
            importDraft = input.getValue();
            importError = "";
        });
        Element actions = node(leftBody, "div", "ua-toolbar-row", "");
        button(actions, "从剪贴板粘贴", () -> {
            importDraft = Minecraft.getInstance().keyboardHandler.getClipboard();
            input.setValue(importDraft);
            parseImportDraft();
        });
        button(actions, "解析预览", () -> {
            importDraft = input.getValue();
            parseImportDraft();
        });
        Element clear = button(actions, "清空", () -> {
            importDraft = "";
            importPreviewStack = null;
            importError = "";
            renderPage();
        });
        clear.setDisabled(importDraft.isBlank() && importPreviewStack == null);

        Element right = panel(grid, "ua-import-right");
        panelHead(right, "解析预览", null, null);
        Element rightBody = panelBody(right);
        if (!importError.isBlank()) {
            node(rightBody, "p", "alert alert-warning", importError);
            emptyState(rightBody, "解析失败", "请检查改枪码是否完整，以及对应的 TaCZ 或 SBW 型号是否已加载。");
        } else if (importPreviewStack == null) {
            emptyState(rightBody, "等待改枪码", "粘贴后点击“解析预览”，这里会显示枪械、配件与性能摘要。");
        } else {
            ArmoryEntry previewEntry = importedEntry(importPreviewStack);
            Element previewCard = node(rightBody, "div", "ua-import-preview", "");
            Element preview = preview(previewCard, importPreviewStack);
            preview.setAttribute("class", "ua-import-preview-item");
            Element head = node(previewCard, "div", "ua-import-preview-head", "");
            node(head, "div", "ua-hero-name", previewEntry.name());
            node(head, "div", "ua-anno", typeLabel(previewEntry) + " · " + shortCode(previewEntry)
                    + " · 配件 " + previewEntry.attachmentCount());
            Element tags = node(previewCard, "div", "ua-tags", "");
            node(tags, "span", "badge", "改枪码预览");
            node(tags, "span", "badge", "只读");
            renderStats(previewCard, previewEntry);
            Element previewActions = node(previewCard, "div", "ua-toolbar-row", "");
            button(previewActions, "打开预览详情", () -> openDetails(previewEntry));
        }
    }

    private void parseImportDraft() {
        String text = importDraft == null ? "" : importDraft.strip();
        if (text.isEmpty()) {
            importPreviewStack = null;
            importError = "请先粘贴一条改枪码。";
            renderPage();
            return;
        }
        if (text.length() > 65536) {
            importPreviewStack = null;
            importError = "改枪码过长，无法解析。";
            renderPage();
            return;
        }
        try {
            ItemStack stack = GunTemplateCodecs.share().createPreviewStack(
                    GunTemplateCodecs.share().importCode(text));
            if (stack.isEmpty() || ArmoryItemIdentity.kind(stack) != ArmoryItemIdentity.Kind.GUN) {
                throw new IllegalArgumentException("改枪码没有解析出枪械");
            }
            importPreviewStack = stack;
            importError = "";
        } catch (RuntimeException exception) {
            importPreviewStack = null;
            importError = "无法解析改枪码：" + exception.getMessage();
        }
        renderPage();
    }

    private ArmoryEntry importedEntry(ItemStack stack) {
        return new ArmoryEntry(ArmoryItemIdentity.key(stack), stack, BigInteger.ZERO,
                List.of(), ArmoryEntry.Origin.IMPORT, -1);
    }


    private void endSession() {
        if (!ended) {
            ended = true;
            closeEquipmentDialog();
            closeContextMenu();
            ArmoryNetwork.request("close", -1, "", 0, 0);
            ArmoryClientState.close();
            if (Minecraft.getInstance().player != null) {
                ArmoryManager.unbind(Minecraft.getInstance().player);
            }
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (contextMenuLayer != null && keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            closeContextMenu();
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && detailTab == 1) {
            if (equipmentDialog != null) closeEquipmentDialog();
            else finishEditor();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        endSession();
        super.onClose();
    }

    @Override
    public void removed() {
        endSession();
        super.removed();
    }

    private record SourceAttachment(String id, String slot, ItemStack stack, boolean target) { }

    private record AttachmentSource(String location, String label, String kind, String slot, long count,
                                    ItemStack stack, List<SourceAttachment> attachments) { }

    private record AttachmentOption(String id, String type, long unlocks, long occupied, long idle, long loose,
                                    int state, boolean craftable, String recipe, String reason,
                                    boolean installed, List<AttachmentSource> sources) { }

    private record Route(Page page, ArmoryEntry entry, int index) { }
    private enum View { PREVIEW, GRID, LIST, TABLE, COMPACT }
    private enum GroupBy {
        TYPE("类型 / 槽位"), AMMO("口径"), NAMESPACE("来源模组"), FAVORITE("收藏"), ORIGIN("来源");
        private final String label;
        GroupBy(String label) { this.label = label; }
    }
    private enum Page {
        HOME("军械库主页"), INVENTORY("库存管理"), CATALOGUE("军备总览"), FAVORITE("收藏夹"),
        RECENT("最近浏览"), IMPORT("改枪码导入"), DETAIL("枪械详情");
        private final String title;
        Page(String title) { this.title = title; }
    }
}
