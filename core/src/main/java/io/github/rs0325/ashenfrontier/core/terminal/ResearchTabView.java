package io.github.rs0325.ashenfrontier.core.terminal;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.rs0325.ashenfrontier.core.guide.GuideRegistry;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.RecipeViewerBridge;
import io.github.rs0325.ashenfrontier.core.research.ResearchDefinitionsUpdate;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgressUpdate;
import io.github.rs0325.ashenfrontier.core.research.ResearchTree;
import io.github.rs0325.ashenfrontier.core.research.ResearchTreeLayout;
import io.github.rs0325.ashenfrontier.core.research.ResearchUiMetrics;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.advancements.AdvancementWidgetType;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/** 個人端末「研究」タブの2ペインUI（自動配置DAGツリー＋選択ノード詳細パネル）。 */
final class ResearchTabView implements TerminalTabs.TabView {
    private static final int SUBBAR_HEIGHT = ResearchUiMetrics.SUBBAR_HEIGHT;
    private static final int CANVAS_FOOTER_HEIGHT = ResearchUiMetrics.CANVAS_FOOTER_HEIGHT;
    private static final int NODE_SIZE = ResearchUiMetrics.NODE_SIZE;
    private static final int COL_STEP = ResearchUiMetrics.COL_STEP;
    private static final int ROW_STEP = ResearchUiMetrics.ROW_STEP;
    private static final float MIN_ZOOM = 0.55f;
    private static final float MAX_ZOOM = 1.6f;
    private static final float ITEM_OVERLAY_Z = 200.0f;
    private static final ItemStack FALLBACK_BOOK = new ItemStack(Items.BOOK);

    private static final int COLOR_CANVAS_BG = 0xFF11161E;
    private static final int COLOR_CANVAS_GRID = 0xFF192230;
    private static final int COLOR_PANEL_BG = 0xFF151C26;
    private static final int COLOR_BORDER = 0xFF39465A;
    private static final int COLOR_EDGE_OUTLINE = 0xFF090C11;
    private static final int COLOR_EDGE_LOCKED = 0xFF545C6C;
    private static final int COLOR_EDGE_UNLOCKED = 0xFF5CCC70;
    private static final int COLOR_EDGE_SELECTED = 0xFF66CCFF;
    private static final int COLOR_AVAILABLE_GLOW = 0xFFDA9A38;
    private static final int COLOR_SELECTED_RING = 0xFF66CCFF;
    private static final int COLOR_SECTION_HEADER = 0xFF7CB7FF;
    private static final int COLOR_TEXT_PRIMARY = 0xFFF0F4FA;
    private static final int COLOR_TEXT_MUTED = 0xFFA2B0C4;
    private static final int COLOR_UNLOCKED_TEXT = 0xFF6EE084;
    private static final int COLOR_AVAILABLE_TEXT = 0xFFF3B855;

    private final TerminalScreen screen;
    private int areaX;
    private int areaY;
    private int areaWidth;
    private int areaHeight;

    private int canvasX;
    private int canvasY;
    private int canvasW;
    private int canvasH;
    private int detailX;
    private int detailY;
    private int detailW;
    private int detailH;

    private int cachedVersion = -1;
    private Integer activeTierFilter;
    private String selectedId;

    private List<ResearchDefinitionsUpdate.Definition> allDefinitions = List.of();
    private Map<String, ResearchDefinitionsUpdate.Definition> definitionById = Map.of();
    private List<Integer> availableTiers = List.of();
    private ResearchTreeLayout.Result layout = new ResearchTreeLayout.Result(Map.of(), List.of(), 0, 0);
    private Map<String, ItemStack> iconById = Map.of();
    private Map<String, List<ItemStack>> unlocksById = Map.of();

    private double panX;
    private double panY;
    private float zoom = 1.0f;
    private boolean dragging;
    private boolean viewInitialized;

    private double detailScroll;
    private int detailContentHeight;
    private final List<ClickablePrereq> prereqHits = new ArrayList<>();
    private final List<ClickableUnlock> unlockHits = new ArrayList<>();

    ResearchTabView(TerminalScreen screen) {
        this.screen = screen;
    }

    private enum NodeState { UNLOCKED, AVAILABLE, LOCKED }

    private record ClickablePrereq(String id, int x, int y, int w, int h) {}

    private record ClickableUnlock(ItemStack stack, int x, int y, int w, int h) {}

    private record FilterOption(Integer tier, Component label, int width) {}

    @Override
    public void init(int x, int y, int width, int height, Consumer<AbstractWidget> addWidget) {
        this.areaX = x;
        this.areaY = y;
        this.areaWidth = width;
        this.areaHeight = height;

        ResearchUiMetrics.PaneBounds panes = ResearchUiMetrics.computePanes(x, y, width, height);
        this.canvasX = panes.canvasX();
        this.canvasY = panes.canvasY();
        this.canvasW = panes.canvasW();
        this.canvasH = panes.canvasH();
        this.detailX = panes.detailX();
        this.detailY = panes.detailY();
        this.detailW = panes.detailW();
        this.detailH = panes.detailH();

        ensureCacheUpToDate(false);
        buildSubbar(addWidget);
        if (!viewInitialized) {
            resetView();
            viewInitialized = true;
        }
    }

    @Override
    public void onTick() {
        if (cachedVersion != ResearchDefinitionsUpdate.clientVersion()) {
            ensureCacheUpToDate(true);
            screen.rebuildCurrentTab();
        }
    }

    private void buildSubbar(Consumer<AbstractWidget> addWidget) {
        Font font = Minecraft.getInstance().font;
        Component resetLabel = Component.translatable("terminal.ashen_frontier.research.reset_view");
        int resetW = Math.min(Math.max(48, font.width(resetLabel) + 12), Math.max(48, areaWidth / 3));
        addWidget.accept(Button.builder(resetLabel, button -> resetView())
                .bounds(areaX + areaWidth - resetW, areaY, resetW, SUBBAR_HEIGHT).build());

        int availableFilterWidth = Math.max(0, areaWidth - resetW - 4);
        List<FilterOption> options = new ArrayList<>();
        Component allLabel = Component.translatable("terminal.ashen_frontier.research.filter.all");
        options.add(new FilterOption(null, allLabel, Math.max(36, font.width(allLabel) + 12)));
        for (int tier : availableTiers) {
            Component tierLabel = tier == ResearchTreeLayout.UNCLASSIFIED_TIER
                    ? Component.translatable("terminal.ashen_frontier.research.filter.other")
                    : Component.translatable("terminal.ashen_frontier.research.filter.tier", tier);
            options.add(new FilterOption(tier, tierLabel, Math.max(40, font.width(tierLabel) + 12)));
        }

        int totalWidth = options.stream().mapToInt(FilterOption::width).sum()
                + Math.max(0, options.size() - 1) * 3;
        if (totalWidth <= availableFilterWidth) {
            int cursorX = areaX;
            for (FilterOption option : options) {
                Button btn = Button.builder(option.label(), button -> setTierFilter(option.tier()))
                        .bounds(cursorX, areaY, option.width(), SUBBAR_HEIGHT).build();
                btn.active = !sameTier(activeTierFilter, option.tier());
                addWidget.accept(btn);
                cursorX += option.width() + 3;
            }
            return;
        }

        // 将来Tierが増えて1行に収まらない場合は [<] [現在フィルタ] [>] へ自動切替する
        int currentIndex = 0;
        for (int i = 0; i < options.size(); i++) {
            if (sameTier(activeTierFilter, options.get(i).tier())) {
                currentIndex = i;
                break;
            }
        }
        int navW = 18;
        int labelW = Math.max(36, availableFilterWidth - navW * 2 - 4);
        int prevIndex = (currentIndex - 1 + options.size()) % options.size();
        int nextIndex = (currentIndex + 1) % options.size();
        FilterOption current = options.get(currentIndex);
        addWidget.accept(Button.builder(Component.literal("<"),
                button -> setTierFilter(options.get(prevIndex).tier()))
                .bounds(areaX, areaY, navW, SUBBAR_HEIGHT).build());
        addWidget.accept(Button.builder(current.label(),
                button -> setTierFilter(options.get(nextIndex).tier()))
                .bounds(areaX + navW + 2, areaY, labelW, SUBBAR_HEIGHT).build());
        addWidget.accept(Button.builder(Component.literal(">"),
                button -> setTierFilter(options.get(nextIndex).tier()))
                .bounds(areaX + navW + 2 + labelW + 2, areaY, navW, SUBBAR_HEIGHT).build());
    }

    private static boolean sameTier(Integer a, Integer b) {
        return a == null ? b == null : a.equals(b);
    }

    private void setTierFilter(Integer tier) {
        this.activeTierFilter = tier;
        rebuildLayoutForFilter();
        resetView();
        screen.rebuildCurrentTab();
    }

    private void ensureCacheUpToDate(boolean force) {
        int version = ResearchDefinitionsUpdate.clientVersion();
        if (!force && cachedVersion == version) return;
        cachedVersion = version;
        allDefinitions = ResearchDefinitionsUpdate.clientDefinitions();
        Map<String, ResearchDefinitionsUpdate.Definition> byId = new LinkedHashMap<>();
        Set<Integer> tiers = new TreeSet<>();
        for (var def : allDefinitions) {
            byId.put(def.id(), def);
            tiers.add(ResearchTreeLayout.tierOf(def.id()));
        }
        definitionById = Map.copyOf(byId);
        availableTiers = List.copyOf(tiers);
        if (activeTierFilter != null && !tiers.contains(activeTierFilter)) {
            activeTierFilter = null;
        }
        resolveIconsAndUnlocks();
        rebuildLayoutForFilter();
    }

    private void rebuildLayoutForFilter() {
        List<ResearchTreeLayout.NodeSpec> specs = new ArrayList<>();
        for (var def : allDefinitions) {
            if (activeTierFilter == null || ResearchTreeLayout.tierOf(def.id()) == activeTierFilter) {
                specs.add(new ResearchTreeLayout.NodeSpec(def.id(), def.prerequisites()));
            }
        }
        layout = ResearchTreeLayout.compute(specs);
        if (selectedId == null || !layout.nodes().containsKey(selectedId)) {
            selectedId = pickInitialSelection();
            detailScroll = 0;
        }
    }

    private String pickInitialSelection() {
        String firstLocked = null;
        String firstAny = null;
        for (String id : layout.nodes().keySet()) {
            if (firstAny == null) firstAny = id;
            var def = definitionById.get(id);
            if (def == null) continue;
            NodeState state = nodeState(def);
            if (state == NodeState.AVAILABLE) return id;
            if (state == NodeState.LOCKED && firstLocked == null) firstLocked = id;
        }
        return firstLocked != null ? firstLocked : firstAny;
    }

    private void resolveIconsAndUnlocks() {
        var mc = Minecraft.getInstance();
        RecipeManager recipes = mc.level != null ? mc.level.getRecipeManager() : null;
        RegistryAccess registries = mc.level != null ? mc.level.registryAccess() : null;

        Map<String, ItemStack> icons = new LinkedHashMap<>();
        Map<String, List<ItemStack>> unlocksMap = new LinkedHashMap<>();

        for (var def : allDefinitions) {
            List<ItemStack> items = collectUnlockItems(def, recipes, registries);
            unlocksMap.put(def.id(), items);

            String iconId = ResearchTreeLayout.resolveIconId(
                    def.icon(),
                    def.unlocks(),
                    def.unlockItems(),
                    recipeId -> firstRecipeOutputId(recipeId, recipes, registries),
                    ResearchTabView::itemExists);
            icons.put(def.id(), stackForIconId(iconId));
        }
        iconById = Map.copyOf(icons);
        unlocksById = Map.copyOf(unlocksMap);
    }

    private static List<ItemStack> collectUnlockItems(ResearchDefinitionsUpdate.Definition def,
                                                      RecipeManager recipes,
                                                      RegistryAccess registries) {
        Map<Item, ItemStack> deduplicated = new LinkedHashMap<>();
        if (recipes != null) {
            for (String recipeIdStr : def.unlocks()) {
                ResourceLocation recipeId = ResourceLocation.tryParse(recipeIdStr);
                if (recipeId == null) continue;
                Optional<RecipeHolder<?>> holder = recipes.byKey(recipeId);
                if (holder.isEmpty()) continue;
                var recipe = holder.get().value();
                if (recipe instanceof CommonRecipe common) {
                    for (ItemStack out : common.outputs()) {
                        if (!out.isEmpty()) deduplicated.putIfAbsent(out.getItem(), out.copyWithCount(1));
                    }
                } else if (registries != null) {
                    ItemStack out = recipe.getResultItem(registries);
                    if (!out.isEmpty()) deduplicated.putIfAbsent(out.getItem(), out.copyWithCount(1));
                }
            }
        }
        for (String itemId : def.unlockItems()) {
            ItemStack stack = optionalStackForItemId(itemId);
            if (!stack.isEmpty()) deduplicated.putIfAbsent(stack.getItem(), stack);
        }
        return List.copyOf(deduplicated.values());
    }

    private static String firstRecipeOutputId(String recipeIdStr, RecipeManager recipes,
                                              RegistryAccess registries) {
        if (recipes == null) return null;
        ResourceLocation recipeId = ResourceLocation.tryParse(recipeIdStr);
        if (recipeId == null) return null;
        Optional<RecipeHolder<?>> holder = recipes.byKey(recipeId);
        if (holder.isEmpty()) return null;
        var recipe = holder.get().value();
        ItemStack out = ItemStack.EMPTY;
        if (recipe instanceof CommonRecipe common && !common.outputs().isEmpty()) {
            out = common.outputs().getFirst();
        } else if (registries != null) {
            out = recipe.getResultItem(registries);
        }
        if (out.isEmpty()) return null;
        return BuiltInRegistries.ITEM.getKey(out.getItem()).toString();
    }

    private static boolean itemExists(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        return id != null && BuiltInRegistries.ITEM.containsKey(id) && BuiltInRegistries.ITEM.get(id) != Items.AIR;
    }

    private static ItemStack optionalStackForItemId(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            Item item = BuiltInRegistries.ITEM.get(id);
            if (item != Items.AIR) return new ItemStack(item);
        }
        return ItemStack.EMPTY;
    }

    private static ItemStack stackForIconId(String itemId) {
        ItemStack direct = optionalStackForItemId(itemId);
        if (!direct.isEmpty()) return direct;
        ItemStack fallback = optionalStackForItemId(ResearchTree.DEFAULT_ICON);
        return fallback.isEmpty() ? FALLBACK_BOOK : fallback;
    }

    private void resetView() {
        zoom = 1.0f;
        panX = 0;
        panY = 0;
        if (!layout.nodes().isEmpty()) {
            double treeW = layout.maxColumn() * COL_STEP + NODE_SIZE + 56;
            double treeH = layout.maxRow() * ROW_STEP + NODE_SIZE + 34;
            int viewH = Math.max(40, canvasH - CANVAS_FOOTER_HEIGHT);
            float fitX = (float) ((canvasW - 16) / Math.max(1.0, treeW));
            float fitY = (float) ((viewH - 16) / Math.max(1.0, treeH));
            zoom = Mth.clamp(Math.min(1.0f, Math.min(fitX, fitY)), MIN_ZOOM, 1.0f);
        }
    }

    void focusResearch(String id) {
        ensureCacheUpToDate(false);
        focusNode(id);
    }

    private void focusNode(String id) {
        if (!layout.nodes().containsKey(id) && activeTierFilter != null) {
            activeTierFilter = null;
            rebuildLayoutForFilter();
            screen.rebuildCurrentTab();
        }
        var placed = layout.nodes().get(id);
        if (placed == null) return;
        selectedId = id;
        detailScroll = 0;
        double wx = placed.column() * COL_STEP + NODE_SIZE * 0.5;
        double wy = placed.row() * ROW_STEP + NODE_SIZE * 0.5;
        panX = -(wx - treeCenterX()) * zoom;
        panY = -(wy - treeCenterY()) * zoom;
    }

    private double treeCenterX() {
        return (layout.maxColumn() * COL_STEP + NODE_SIZE) * 0.5;
    }

    private double treeCenterY() {
        return (layout.maxRow() * ROW_STEP + NODE_SIZE) * 0.5;
    }

    private double canvasCenterX() {
        return canvasX + canvasW * 0.5;
    }

    private double canvasCenterY() {
        return canvasY + Math.max(0, canvasH - CANVAS_FOOTER_HEIGHT) * 0.5;
    }

    private double worldToScreenX(double wx) {
        return canvasCenterX() + (wx - treeCenterX()) * zoom + panX;
    }

    private double worldToScreenY(double wy) {
        return canvasCenterY() + (wy - treeCenterY()) * zoom + panY;
    }

    private NodeState nodeState(ResearchDefinitionsUpdate.Definition def) {
        if (ResearchProgressUpdate.isClientUnlocked(ResourceLocation.parse(def.id()))) {
            return NodeState.UNLOCKED;
        }
        for (String prereq : def.prerequisites()) {
            if (!ResearchProgressUpdate.isClientUnlocked(ResourceLocation.parse(prereq))) {
                return NodeState.LOCKED;
            }
        }
        return NodeState.AVAILABLE;
    }

    private int completedConditions(ResearchDefinitionsUpdate.Definition def) {
        int done = 0;
        for (var condition : def.conditions()) {
            if (ResearchProgressUpdate.isClientConditionComplete(
                    ResourceLocation.parse(condition.type()), condition.id())) {
                done++;
            }
        }
        return done;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        if (allDefinitions.isEmpty()) {
            graphics.fill(canvasX, canvasY, detailX + detailW, canvasY + canvasH, COLOR_PANEL_BG);
            drawBorder(graphics, canvasX, canvasY, (detailX + detailW) - canvasX, canvasH, COLOR_BORDER);
            graphics.drawCenteredString(font, Component.translatable("terminal.ashen_frontier.research.empty"),
                    areaX + areaWidth / 2, canvasY + canvasH / 2 - 4, COLOR_TEXT_MUTED);
            return;
        }

        List<Component> pendingTooltip = renderCanvas(graphics, font, mouseX, mouseY);
        List<Component> detailTooltip = renderDetailPanel(graphics, font, mouseX, mouseY);
        if (detailTooltip != null) pendingTooltip = detailTooltip;
        if (pendingTooltip != null && !pendingTooltip.isEmpty()) {
            graphics.renderTooltip(font, pendingTooltip, Optional.empty(), mouseX, mouseY);
        }
    }

    private List<Component> renderCanvas(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        int viewBottom = Math.max(canvasY + 1, canvasY + canvasH - CANVAS_FOOTER_HEIGHT);
        graphics.fill(canvasX, canvasY, canvasX + canvasW, canvasY + canvasH, COLOR_CANVAS_BG);
        drawBorder(graphics, canvasX, canvasY, canvasW, canvasH, COLOR_BORDER);

        graphics.enableScissor(canvasX + 1, canvasY + 1, canvasX + canvasW - 1, viewBottom);

        // 背景グリッド
        int gridStep = Math.max(12, Math.round(20 * zoom));
        int offsetX = Math.floorMod((int) Math.round(panX), gridStep);
        int offsetY = Math.floorMod((int) Math.round(panY), gridStep);
        for (int gx = canvasX + offsetX; gx < canvasX + canvasW; gx += gridStep) {
            graphics.vLine(gx, canvasY + 1, viewBottom - 1, COLOR_CANVAS_GRID);
        }
        for (int gy = canvasY + offsetY; gy < viewBottom; gy += gridStep) {
            graphics.hLine(canvasX + 1, canvasX + canvasW - 2, gy, COLOR_CANVAS_GRID);
        }

        // 接続線（非選択→選択の順で2パス描画）
        renderEdges(graphics, false, viewBottom);
        renderEdges(graphics, true, viewBottom);

        // ノード描画
        List<Component> hoveredTooltip = null;
        boolean insideCanvas = mouseX >= canvasX + 1 && mouseX < canvasX + canvasW - 1
                && mouseY >= canvasY + 1 && mouseY < viewBottom;
        int maxLabelWidth = ResearchUiMetrics.maxNodeLabelWidth(zoom);

        for (var placed : layout.nodes().values()) {
            var def = definitionById.get(placed.id());
            if (def == null) continue;
            double wx = placed.column() * COL_STEP;
            double wy = placed.row() * ROW_STEP;
            int sx = (int) Math.round(worldToScreenX(wx));
            int sy = (int) Math.round(worldToScreenY(wy));
            int scaledNode = Math.max(14, Math.round(NODE_SIZE * zoom));

            // 範囲外カリング
            if (sx + scaledNode + maxLabelWidth < canvasX || sx - maxLabelWidth > canvasX + canvasW
                    || sy + scaledNode + 18 < canvasY || sy - 8 > viewBottom) {
                continue;
            }

            NodeState state = nodeState(def);
            boolean selected = placed.id().equals(selectedId);

            graphics.pose().pushPose();
            graphics.pose().translate(sx, sy, 0);
            graphics.pose().scale(zoom, zoom, 1.0f);

            if (selected) {
                graphics.fill(-2, -2, NODE_SIZE + 2, NODE_SIZE + 2, COLOR_SELECTED_RING);
            } else if (state == NodeState.AVAILABLE) {
                graphics.fill(-1, -1, NODE_SIZE + 1, NODE_SIZE + 1, COLOR_AVAILABLE_GLOW);
            }

            AdvancementWidgetType widgetType = state == NodeState.UNLOCKED
                    ? AdvancementWidgetType.OBTAINED : AdvancementWidgetType.UNOBTAINED;
            AdvancementType advType = switch (def.frame()) {
                case TASK -> AdvancementType.TASK;
                case GOAL -> AdvancementType.GOAL;
                case CHALLENGE -> AdvancementType.CHALLENGE;
            };
            RenderSystem.enableBlend();
            graphics.blitSprite(widgetType.frameSprite(advType), 0, 0, NODE_SIZE, NODE_SIZE);
            RenderSystem.disableBlend();

            ItemStack icon = iconById.getOrDefault(def.id(), FALLBACK_BOOK);
            graphics.renderFakeItem(icon, 5, 5);

            // アイテム（z≈150）の前面に減光オーバーレイと状態バッジを描画する
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, ITEM_OVERLAY_Z);
            if (state == NodeState.LOCKED) {
                graphics.fill(3, 3, NODE_SIZE - 3, NODE_SIZE - 3, 0x8810151E);
            }
            drawNodeBadge(graphics, font, def, state);
            graphics.pose().popPose();

            graphics.pose().popPose();

            // ノード下の短縮タイトル（ズーム倍率に応じた列間安全幅で省略）
            Component title = Component.translatable(def.name());
            String trimmed = ellipsize(font, title.getString(), maxLabelWidth);
            int labelW = font.width(trimmed);
            int labelCenterX = sx + scaledNode / 2;
            int labelY = sy + scaledNode + 3;
            int pillBg = selected ? 0xDD1A4A73 : 0xB80E141D;
            graphics.fill(labelCenterX - labelW / 2 - 3, labelY - 1,
                    labelCenterX + labelW / 2 + 3, labelY + 9, pillBg);
            int labelColor = switch (state) {
                case UNLOCKED -> COLOR_TEXT_PRIMARY;
                case AVAILABLE -> 0xFFFFE0A3;
                case LOCKED -> COLOR_TEXT_MUTED;
            };
            graphics.drawString(font, trimmed, labelCenterX - labelW / 2, labelY, labelColor, false);

            if (insideCanvas && mouseX >= sx - 2 && mouseX <= sx + scaledNode + 2
                    && mouseY >= sy - 2 && mouseY <= sy + scaledNode + 2) {
                hoveredTooltip = List.of(title, stateComponent(def, state));
            }
        }

        graphics.disableScissor();

        // フッター凡例・操作ヒント（シザーで枠内クリップ）
        if (viewBottom < canvasY + canvasH - 1) {
            graphics.enableScissor(canvasX + 1, viewBottom, canvasX + canvasW - 1, canvasY + canvasH - 1);
            graphics.fill(canvasX + 1, viewBottom, canvasX + canvasW - 1, canvasY + canvasH - 1, 0xFF0E131B);
            graphics.hLine(canvasX + 1, canvasX + canvasW - 2, viewBottom, COLOR_BORDER);
            int ly = viewBottom + 3;
            int lx = canvasX + 5;
            lx = drawLegendItem(graphics, font, lx, ly, 0xFFD9A441, "terminal.ashen_frontier.research.legend.unlocked");
            lx = drawLegendItem(graphics, font, lx, ly, COLOR_AVAILABLE_GLOW, "terminal.ashen_frontier.research.legend.available");
            lx = drawLegendItem(graphics, font, lx, ly, COLOR_EDGE_LOCKED, "terminal.ashen_frontier.research.legend.locked");

            Component hint = Component.translatable("terminal.ashen_frontier.research.controls_hint");
            int hintW = font.width(hint);
            if (lx + 6 + hintW <= canvasX + canvasW - 5) {
                graphics.drawString(font, hint, canvasX + canvasW - hintW - 5, ly, COLOR_TEXT_MUTED, false);
            }
            graphics.disableScissor();
        }
        return hoveredTooltip;
    }

    private static String ellipsize(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        int ellipsisW = font.width("…");
        String trimmed = font.plainSubstrByWidth(text, Math.max(0, maxWidth - ellipsisW));
        return trimmed.isEmpty() ? "…" : trimmed + "…";
    }

    private void drawNodeBadge(GuiGraphics graphics, Font font, ResearchDefinitionsUpdate.Definition def, NodeState state) {
        String text;
        int bg;
        int fg;
        switch (state) {
            case UNLOCKED -> {
                text = "✓";
                bg = 0xFF287A3E;
                fg = 0xFFFFFFFF;
            }
            case AVAILABLE -> {
                text = completedConditions(def) + "/" + def.conditions().size();
                bg = 0xFFC57B1C;
                fg = 0xFFFFFFFF;
            }
            default -> {
                text = Component.translatable("terminal.ashen_frontier.research.badge.locked").getString();
                bg = 0xFF333D4D;
                fg = 0xFFB8C4D4;
            }
        }
        int tw = font.width(text);
        int bw = Math.max(10, tw + 4);
        int bh = 10;
        int bx = NODE_SIZE - bw + 3;
        int by = NODE_SIZE - bh + 3;
        graphics.fill(bx - 1, by - 1, bx + bw + 1, by + bh + 1, COLOR_EDGE_OUTLINE);
        graphics.fill(bx, by, bx + bw, by + bh, bg);
        graphics.drawString(font, text, bx + (bw - tw) / 2, by + 1, fg, false);
    }

    private int drawLegendItem(GuiGraphics graphics, Font font, int x, int y, int swatchColor, String key) {
        graphics.fill(x, y + 1, x + 6, y + 7, swatchColor);
        Component label = Component.translatable(key);
        graphics.drawString(font, label, x + 8, y, COLOR_TEXT_MUTED, false);
        return x + 12 + font.width(label);
    }

    private void renderEdges(GuiGraphics graphics, boolean selectedPass, int viewBottom) {
        for (var edge : layout.edges()) {
            boolean touchesSelected = edge.fromId().equals(selectedId) || edge.toId().equals(selectedId);
            if (touchesSelected != selectedPass) continue;

            var from = layout.nodes().get(edge.fromId());
            var to = layout.nodes().get(edge.toId());
            if (from == null || to == null) continue;

            int x1 = (int) Math.round(worldToScreenX(from.column() * COL_STEP + NODE_SIZE));
            int y1 = (int) Math.round(worldToScreenY(from.row() * ROW_STEP + NODE_SIZE * 0.5));
            int x2 = (int) Math.round(worldToScreenX(to.column() * COL_STEP));
            int y2 = (int) Math.round(worldToScreenY(to.row() * ROW_STEP + NODE_SIZE * 0.5));

            // 範囲外カリング
            int minX = Math.min(x1, x2);
            int maxX = Math.max(x1, x2);
            int minY = Math.min(y1, y2);
            int maxY = Math.max(y1, y2);
            if (maxX < canvasX || minX > canvasX + canvasW || maxY < canvasY || minY > viewBottom) {
                continue;
            }

            boolean parentUnlocked = ResearchProgressUpdate.isClientUnlocked(ResourceLocation.parse(edge.fromId()));
            int lineColor = touchesSelected ? COLOR_EDGE_SELECTED
                    : (parentUnlocked ? COLOR_EDGE_UNLOCKED : COLOR_EDGE_LOCKED);
            int midX = ResearchUiMetrics.computeEdgeMidX(x1, x2, zoom);

            // 黒縁取り付き直交接続線
            drawOutlinedHLine(graphics, x1, midX, y1, lineColor);
            drawOutlinedVLine(graphics, midX, y1, y2, lineColor);
            drawOutlinedHLine(graphics, midX, x2, y2, lineColor);
        }
    }

    private static void drawOutlinedHLine(GuiGraphics graphics, int x1, int x2, int y, int color) {
        int left = Math.min(x1, x2);
        int right = Math.max(x1, x2);
        graphics.fill(left, y - 1, right + 1, y + 2, COLOR_EDGE_OUTLINE);
        graphics.fill(left, y, right + 1, y + 1, color);
    }

    private static void drawOutlinedVLine(GuiGraphics graphics, int x, int y1, int y2, int color) {
        int top = Math.min(y1, y2);
        int bottom = Math.max(y1, y2);
        graphics.fill(x - 1, top, x + 2, bottom + 1, COLOR_EDGE_OUTLINE);
        graphics.fill(x, top, x + 1, bottom + 1, color);
    }

    private static int drawWrapped(GuiGraphics graphics, Font font, Component text,
                                   int x, int y, int maxWidth, int color) {
        int cy = y;
        for (FormattedCharSequence line : font.split(text, Math.max(24, maxWidth))) {
            graphics.drawString(font, line, x, cy, color, false);
            cy += 10;
        }
        return cy;
    }

    private List<Component> renderDetailPanel(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        graphics.fill(detailX, detailY, detailX + detailW, detailY + detailH, COLOR_PANEL_BG);
        drawBorder(graphics, detailX, detailY, detailW, detailH, COLOR_BORDER);

        prereqHits.clear();
        unlockHits.clear();
        var def = selectedId != null ? definitionById.get(selectedId) : null;
        if (def == null) return null;

        int pad = 6;
        int innerX = detailX + pad;
        int innerW = Math.max(40, detailW - pad * 2 - 4);
        int clipTop = detailY + 1;
        int clipBottom = detailY + detailH - 1;

        graphics.enableScissor(detailX + 1, clipTop, detailX + detailW - 1, clipBottom);

        int cursorY = detailY + pad - (int) Math.round(detailScroll);
        int startY = cursorY;
        NodeState state = nodeState(def);

        // 1. ヘッダー（アイコン枠＋タイトル＋状態＋Tier、すべて折り返し対応）
        AdvancementWidgetType widgetType = state == NodeState.UNLOCKED
                ? AdvancementWidgetType.OBTAINED : AdvancementWidgetType.UNOBTAINED;
        AdvancementType advType = switch (def.frame()) {
            case TASK -> AdvancementType.TASK;
            case GOAL -> AdvancementType.GOAL;
            case CHALLENGE -> AdvancementType.CHALLENGE;
        };
        RenderSystem.enableBlend();
        graphics.blitSprite(widgetType.frameSprite(advType), innerX, cursorY, NODE_SIZE, NODE_SIZE);
        RenderSystem.disableBlend();
        graphics.renderFakeItem(iconById.getOrDefault(def.id(), FALLBACK_BOOK), innerX + 5, cursorY + 5);

        int titleX = innerX + NODE_SIZE + 6;
        int titleMaxW = Math.max(40, innerW - NODE_SIZE - 6);
        int titleY = drawWrapped(graphics, font, Component.translatable(def.name()),
                titleX, cursorY, titleMaxW, COLOR_TEXT_PRIMARY);
        int stateColor = switch (state) {
            case UNLOCKED -> COLOR_UNLOCKED_TEXT;
            case AVAILABLE -> COLOR_AVAILABLE_TEXT;
            case LOCKED -> COLOR_TEXT_MUTED;
        };
        titleY = drawWrapped(graphics, font, stateComponent(def, state),
                titleX, titleY + 1, titleMaxW, stateColor);

        int tier = ResearchTreeLayout.tierOf(def.id());
        Component meta = tier == ResearchTreeLayout.UNCLASSIFIED_TIER
                ? Component.translatable("terminal.ashen_frontier.research.shared")
                : Component.translatable("terminal.ashen_frontier.research.shared_tier", tier);
        titleY = drawWrapped(graphics, font, meta, titleX, titleY + 1, titleMaxW, COLOR_TEXT_MUTED);
        cursorY = Math.max(cursorY + NODE_SIZE + 4, titleY + 3);

        graphics.hLine(innerX, innerX + innerW, cursorY, COLOR_BORDER);
        cursorY += 5;

        // 2. 前提研究チップ
        cursorY = drawWrapped(graphics, font,
                Component.translatable("terminal.ashen_frontier.research.section.prerequisites"),
                innerX, cursorY, innerW, COLOR_SECTION_HEADER) + 2;
        if (def.prerequisites().isEmpty()) {
            cursorY = drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.research.none"),
                    innerX + 2, cursorY, innerW - 2, COLOR_TEXT_MUTED) + 2;
        } else {
            int chipX = innerX;
            int chipH = 14;
            for (String prereqId : def.prerequisites()) {
                boolean met = ResearchProgressUpdate.isClientUnlocked(ResourceLocation.parse(prereqId));
                var prereqDef = definitionById.get(prereqId);
                Component name = prereqDef != null
                        ? Component.translatable(prereqDef.name())
                        : Component.literal(prereqId);
                Component chipText = Component.literal(met ? "✓ " : "□ ").append(name);
                int chipW = Math.min(innerW, font.width(chipText) + 8);
                if (chipX + chipW > innerX + innerW && chipX > innerX) {
                    chipX = innerX;
                    cursorY += chipH + 3;
                }
                boolean hovered = mouseX >= chipX && mouseX <= chipX + chipW
                        && mouseY >= cursorY && mouseY <= cursorY + chipH
                        && mouseY >= clipTop && mouseY < clipBottom;
                int chipBg = met ? (hovered ? 0xFF235935 : 0xFF1A4329) : (hovered ? 0xFF2D394A : 0xFF212A38);
                int chipBorder = hovered ? COLOR_SELECTED_RING : (met ? 0xFF3F8E58 : COLOR_BORDER);
                graphics.fill(chipX, cursorY, chipX + chipW, cursorY + chipH, chipBg);
                drawBorder(graphics, chipX, cursorY, chipW, chipH, chipBorder);
                String trimmed = ellipsize(font, chipText.getString(), chipW - 6);
                graphics.drawString(font, trimmed, chipX + 4, cursorY + 3,
                        met ? COLOR_UNLOCKED_TEXT : COLOR_TEXT_PRIMARY, false);
                prereqHits.add(new ClickablePrereq(prereqId, chipX, cursorY, chipW, chipH));
                chipX += chipW + 4;
            }
            cursorY += chipH + 5;
        }

        // 3. 達成条件チェックリスト
        cursorY = drawWrapped(graphics, font,
                Component.translatable("terminal.ashen_frontier.research.section.conditions"),
                innerX, cursorY, innerW, COLOR_SECTION_HEADER) + 2;
        for (var condition : def.conditions()) {
            boolean done = ResearchProgressUpdate.isClientConditionComplete(
                    ResourceLocation.parse(condition.type()), condition.id());
            Component condLabel = Component.translatableWithFallback(
                    "research_condition." + condition.type().replace(':', '.') + "." + condition.id(),
                    condition.type() + ":" + condition.id());
            Component rowText = Component.literal(done ? "✓ " : "□ ").append(condLabel);
            List<FormattedCharSequence> lines = font.split(rowText, Math.max(24, innerW - 8));
            int boxH = lines.size() * 10 + 6;
            graphics.fill(innerX, cursorY, innerX + innerW, cursorY + boxH, done ? 0xFF173424 : 0xFF1D2430);
            drawBorder(graphics, innerX, cursorY, innerW, boxH, done ? 0xFF3B7F50 : 0xFF2F3A4B);
            int ly = cursorY + 3;
            int color = done ? COLOR_UNLOCKED_TEXT : COLOR_TEXT_PRIMARY;
            for (var line : lines) {
                graphics.drawString(font, line, innerX + 4, ly, color, false);
                ly += 10;
            }
            cursorY += boxH + 3;
        }
        cursorY += 2;

        // 4. 解放されるアイテム・設備一覧
        List<Component> hoveredTooltip = null;
        List<ItemStack> unlocks = unlocksById.getOrDefault(def.id(), List.of());
        cursorY = drawWrapped(graphics, font,
                Component.translatable("terminal.ashen_frontier.research.section.unlocks"),
                innerX, cursorY, innerW, COLOR_SECTION_HEADER) + 2;
        if (unlocks.isEmpty()) {
            cursorY = drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.research.none"),
                    innerX + 2, cursorY, innerW - 2, COLOR_TEXT_MUTED) + 2;
        } else {
            int rowH = 20;
            for (ItemStack stack : unlocks) {
                boolean hovered = mouseX >= innerX && mouseX <= innerX + innerW
                        && mouseY >= cursorY && mouseY <= cursorY + rowH
                        && mouseY >= clipTop && mouseY < clipBottom;
                graphics.fill(innerX, cursorY, innerX + innerW, cursorY + rowH,
                        hovered ? 0xFF263345 : 0xFF1C232F);
                drawBorder(graphics, innerX, cursorY, innerW, rowH, hovered ? COLOR_SELECTED_RING : 0xFF2E3A4C);
                graphics.renderFakeItem(stack, innerX + 2, cursorY + 2);
                Component itemName = stack.getHoverName();
                String trimmed = ellipsize(font, itemName.getString(), Math.max(16, innerW - 24));
                graphics.drawString(font, trimmed, innerX + 22, cursorY + 6, COLOR_TEXT_PRIMARY, false);
                unlockHits.add(new ClickableUnlock(stack, innerX, cursorY, innerW, rowH));
                if (hovered) {
                    List<Component> tips = new ArrayList<>();
                    tips.add(itemName);
                    if (GuideRegistry.findByItem(stack.getItem()) != null) {
                        tips.add(Component.translatable("terminal.ashen_frontier.research.guide_hint")
                                .withStyle(style -> style.withColor(0x7CB7FF)));
                    }
                    if (RecipeViewerBridge.isAvailable()) {
                        tips.add(Component.translatable("terminal.ashen_frontier.research.recipe_hint")
                                .withStyle(style -> style.withColor(0x9AB0CC)));
                    }
                    hoveredTooltip = tips;
                }
                cursorY += rowH + 2;
            }
            cursorY += 2;
        }

        // 5. 研究概要
        cursorY = drawWrapped(graphics, font,
                Component.translatable("terminal.ashen_frontier.research.section.description"),
                innerX, cursorY, innerW, COLOR_SECTION_HEADER) + 2;
        cursorY = drawWrapped(graphics, font, Component.translatable(def.description()),
                innerX, cursorY, innerW, COLOR_TEXT_MUTED);

        detailContentHeight = (cursorY - startY) + pad;
        double maxScroll = Math.max(0, detailContentHeight - detailH);
        detailScroll = Mth.clamp(detailScroll, 0, maxScroll);

        graphics.disableScissor();

        // スクロールバー
        if (maxScroll > 0) {
            int barX = detailX + detailW - 4;
            int trackH = detailH - 6;
            int thumbH = Math.max(16, (int) Math.round((double) detailH * trackH / detailContentHeight));
            int thumbY = detailY + 3 + (int) Math.round((detailScroll / maxScroll) * (trackH - thumbH));
            graphics.fill(barX, detailY + 3, barX + 2, detailY + detailH - 3, 0xFF202A38);
            graphics.fill(barX, thumbY, barX + 2, thumbY + thumbH, 0xFF6B84A6);
        }
        return hoveredTooltip;
    }

    private Component stateComponent(ResearchDefinitionsUpdate.Definition def, NodeState state) {
        return switch (state) {
            case UNLOCKED -> Component.translatable("terminal.ashen_frontier.research.state.unlocked");
            case AVAILABLE -> Component.translatable("terminal.ashen_frontier.research.state.available",
                    completedConditions(def), def.conditions().size());
            case LOCKED -> Component.translatable("terminal.ashen_frontier.research.state.locked");
        };
    }

    private static void drawBorder(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.hLine(x, x + w - 1, y, color);
        graphics.hLine(x, x + w - 1, y + h - 1, color);
        graphics.vLine(x, y, y + h - 1, color);
        graphics.vLine(x + w - 1, y, y + h - 1, color);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int viewBottom = Math.max(canvasY + 1, canvasY + canvasH - CANVAS_FOOTER_HEIGHT);
        if (mouseX >= canvasX && mouseX < canvasX + canvasW && mouseY >= canvasY && mouseY < viewBottom) {
            if (button == 0) {
                int scaledNode = Math.max(14, Math.round(NODE_SIZE * zoom));
                for (var placed : layout.nodes().values()) {
                    int sx = (int) Math.round(worldToScreenX(placed.column() * COL_STEP));
                    int sy = (int) Math.round(worldToScreenY(placed.row() * ROW_STEP));
                    if (mouseX >= sx - 2 && mouseX <= sx + scaledNode + 2
                            && mouseY >= sy - 2 && mouseY <= sy + scaledNode + 2) {
                        selectedId = placed.id();
                        detailScroll = 0;
                        return true;
                    }
                }
                dragging = true;
                return true;
            }
        }
        if (mouseX >= detailX && mouseX < detailX + detailW && mouseY >= detailY && mouseY < detailY + detailH) {
            if (button == 0) {
                for (var hit : prereqHits) {
                    if (mouseX >= hit.x() && mouseX <= hit.x() + hit.w()
                            && mouseY >= hit.y() && mouseY <= hit.y() + hit.h()) {
                        focusNode(hit.id());
                        return true;
                    }
                }
            }
            for (var hit : unlockHits) {
                if (mouseX >= hit.x() && mouseX <= hit.x() + hit.w()
                        && mouseY >= hit.y() && mouseY <= hit.y() + hit.h()) {
                    if (button == 0) {
                        if (TerminalTabs.openGuide(screen, hit.stack())) return true;
                        if (RecipeViewerBridge.openRecipes(hit.stack())) return true;
                    } else if (button == 1) {
                        if (RecipeViewerBridge.openRecipes(hit.stack())) return true;
                    }
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging && button == 0) {
            panX += dragX;
            panY += dragY;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && dragging) {
            dragging = false;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= canvasX && mouseX < canvasX + canvasW && mouseY >= canvasY && mouseY < canvasY + canvasH) {
            float oldZoom = zoom;
            float newZoom = Mth.clamp(oldZoom + (float) (scrollY * 0.1), MIN_ZOOM, MAX_ZOOM);
            if (newZoom != oldZoom) {
                double relX = mouseX - canvasCenterX() - panX;
                double relY = mouseY - canvasCenterY() - panY;
                double ratio = newZoom / oldZoom;
                panX -= relX * (ratio - 1.0);
                panY -= relY * (ratio - 1.0);
                zoom = newZoom;
            }
            return true;
        }
        if (mouseX >= detailX && mouseX < detailX + detailW && mouseY >= detailY && mouseY < detailY + detailH) {
            double maxScroll = Math.max(0, detailContentHeight - detailH);
            detailScroll = Mth.clamp(detailScroll - scrollY * 16.0, 0, maxScroll);
            return true;
        }
        return false;
    }
}
