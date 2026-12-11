package io.github.rs0325.ashenfrontier.core.terminal;

import io.github.rs0325.ashenfrontier.core.guide.GuideEntry;
import io.github.rs0325.ashenfrontier.core.guide.GuideRegistry;
import io.github.rs0325.ashenfrontier.core.research.ResearchDefinitionsUpdate;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgressUpdate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 個人端末「手引き」タブの2ペインUI。
 * 左ペインに検索欄・照準中設備のクイック表示・分野フィルタ・項目一覧、
 * 右ペインに設置条件・操作手順表・停止対処・関連研究ノードへのジャンプを表示する。
 */
final class GuideTabView implements TerminalTabs.TabView {
    private static final int PANE_GAP = 6;
    private static final int SEARCH_HEIGHT = 18;
    private static final int ROW_HEIGHT = 20;
    private static final int CHIP_HEIGHT = 14;
    private static final ItemStack FALLBACK_BOOK = new ItemStack(Items.BOOK);

    private static final int COLOR_LEFT_BG = 0xFF11161E;
    private static final int COLOR_PANEL_BG = 0xFF151C26;
    private static final int COLOR_BORDER = 0xFF39465A;
    private static final int COLOR_SELECTED_RING = 0xFF66CCFF;
    private static final int COLOR_SECTION_HEADER = 0xFF7CB7FF;
    private static final int COLOR_TEXT_PRIMARY = 0xFFF0F4FA;
    private static final int COLOR_TEXT_MUTED = 0xFFA2B0C4;
    private static final int COLOR_UNLOCKED_TEXT = 0xFF6EE084;
    private static final int COLOR_AVAILABLE_TEXT = 0xFFF3B855;
    private static final int COLOR_PLACEMENT_BG = 0xFF152A20;
    private static final int COLOR_PLACEMENT_BORDER = 0xFF3B7F50;
    private static final int COLOR_STEP_BG = 0xFF1B2330;
    private static final int COLOR_STEP_BORDER = 0xFF2F3B4E;
    private static final int COLOR_STEP_META = 0xFF9AC2F0;
    private static final int COLOR_TROUBLE_BG = 0xFF282015;
    private static final int COLOR_TROUBLE_BORDER = 0xFF8C672A;

    private final TerminalScreen screen;
    private int leftX;
    private int leftY;
    private int leftW;
    private int leftH;
    private int rightX;
    private int rightY;
    private int rightW;
    private int rightH;

    private EditBox searchBox;
    private String searchQuery = "";
    private String activeCategory;
    private String selectedEntryId;
    private String aimedEntryId;
    private boolean aimedChecked;
    private int cachedVersion = -1;

    private List<GuideEntry> filteredEntries = List.of();
    private final Map<String, ItemStack> iconCache = new HashMap<>();

    private double listScroll;
    private int listContentHeight;
    private int listTopY;
    private int listBottomY;
    private double detailScroll;
    private int detailContentHeight;

    private ClickRect aimedBannerHit;
    private ClickRect researchJumpHit;
    private final List<CategoryHit> categoryHits = new ArrayList<>();
    private final List<EntryHit> entryHits = new ArrayList<>();

    GuideTabView(TerminalScreen screen) {
        this.screen = screen;
    }

    private record ClickRect(int x, int y, int w, int h) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record CategoryHit(String category, ClickRect rect) {}

    private record EntryHit(String entryId, ClickRect rect) {}

    /** 外部（研究タブの解放アイテム等）から指定エントリを選択する。 */
    void selectEntry(String entryId) {
        if (entryId == null) return;
        this.selectedEntryId = entryId;
        this.activeCategory = null;
        this.searchQuery = "";
        this.detailScroll = 0;
        if (searchBox != null) {
            searchBox.setValue("");
        }
        rebuildFilteredList();
    }

    @Override
    public void init(int x, int y, int width, int height, Consumer<AbstractWidget> addWidget) {
        int usableW = Math.max(0, width - PANE_GAP);
        this.leftW = Mth.clamp((int) Math.round(usableW * 0.36), 115, 185);
        this.rightW = Math.max(80, usableW - this.leftW);
        this.leftX = x;
        this.leftY = y;
        this.leftH = height;
        this.rightX = x + leftW + PANE_GAP;
        this.rightY = y;
        this.rightH = height;

        // 端末を開いた瞬間の照準ブロックを1回だけ確認（毎フレーム視線走査は行わない）
        if (!aimedChecked) {
            aimedChecked = true;
            aimedEntryId = resolveAimedGuideId();
            if (selectedEntryId == null && aimedEntryId != null) {
                selectedEntryId = aimedEntryId;
            }
        }

        ensureLoaded(false);

        Font font = Minecraft.getInstance().font;
        searchBox = new EditBox(font, leftX + 4, leftY + 4, Math.max(40, leftW - 8), SEARCH_HEIGHT,
                Component.translatable("terminal.ashen_frontier.guide.search"));
        searchBox.setHint(Component.translatable("terminal.ashen_frontier.guide.search_hint"));
        searchBox.setMaxLength(64);
        searchBox.setValue(searchQuery);
        searchBox.setResponder(text -> {
            if (!text.equals(searchQuery)) {
                searchQuery = text;
                listScroll = 0;
                rebuildFilteredList();
            }
        });
        addWidget.accept(searchBox);
    }

    @Override
    public void onTick() {
        if (cachedVersion != GuideRegistry.version()) {
            ensureLoaded(true);
        }
    }

    private void ensureLoaded(boolean force) {
        int version = GuideRegistry.version();
        if (!force && cachedVersion == version) return;
        cachedVersion = version;
        iconCache.clear();
        if (activeCategory != null && !GuideRegistry.categories().contains(activeCategory)) {
            activeCategory = null;
        }
        rebuildFilteredList();
    }

    private void rebuildFilteredList() {
        List<GuideEntry> all = GuideRegistry.all();
        String query = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        List<GuideEntry> matches = new ArrayList<>();
        for (GuideEntry entry : all) {
            if (activeCategory != null && !activeCategory.equals(entry.category())) continue;
            if (!query.isEmpty() && !matchesQuery(entry, query)) continue;
            matches.add(entry);
        }
        // 照準中エントリが一覧に含まれる場合は先頭へ寄せる
        if (aimedEntryId != null) {
            for (int i = 1; i < matches.size(); i++) {
                if (matches.get(i).id().equals(aimedEntryId)) {
                    GuideEntry aimed = matches.remove(i);
                    matches.addFirst(aimed);
                    break;
                }
            }
        }
        filteredEntries = List.copyOf(matches);
        if (selectedEntryId == null || GuideRegistry.findById(selectedEntryId) == null) {
            selectedEntryId = filteredEntries.isEmpty() ? null : filteredEntries.getFirst().id();
            detailScroll = 0;
        }
    }

    private static boolean matchesQuery(GuideEntry entry, String lowerQuery) {
        if (entry.id().toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
        if (Component.translatable(entry.titleKey()).getString().toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
        if (entry.summaryKey() != null
                && Component.translatable(entry.summaryKey()).getString().toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return true;
        }
        if (entry.placementKey() != null
                && Component.translatable(entry.placementKey()).getString().toLowerCase(Locale.ROOT).contains(lowerQuery)) {
            return true;
        }
        for (String itemId : entry.items()) {
            if (itemId.toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
            ResourceLocation loc = ResourceLocation.tryParse(itemId);
            if (loc != null && BuiltInRegistries.ITEM.containsKey(loc)) {
                Item item = BuiltInRegistries.ITEM.get(loc);
                if (item != Items.AIR
                        && item.getDescription().getString().toLowerCase(Locale.ROOT).contains(lowerQuery)) {
                    return true;
                }
            }
        }
        for (GuideEntry.Step step : entry.steps()) {
            if (Component.translatable(step.holdKey()).getString().toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
            if (Component.translatable(step.targetKey()).getString().toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
            if (Component.translatable(step.actionKey()).getString().toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
            if (Component.translatable(step.resultKey()).getString().toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
        }
        for (String troubleKey : entry.troubleshootingKeys()) {
            if (Component.translatable(troubleKey).getString().toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
        }
        return false;
    }

    private static String resolveAimedGuideId() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        HitResult hit = mc.hitResult;
        if (!(hit instanceof BlockHitResult blockHit) || hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockState state = mc.level.getBlockState(blockHit.getBlockPos());
        GuideEntry entry = GuideRegistry.findByBlock(state.getBlock());
        return entry != null ? entry.id() : null;
    }

    private ItemStack iconFor(GuideEntry entry) {
        return iconCache.computeIfAbsent(entry.icon(), idStr -> {
            ResourceLocation loc = ResourceLocation.tryParse(idStr);
            if (loc != null && BuiltInRegistries.ITEM.containsKey(loc)) {
                Item item = BuiltInRegistries.ITEM.get(loc);
                if (item != Items.AIR) return new ItemStack(item);
            }
            return FALLBACK_BOOK;
        });
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // ウィジェット（検索欄 EditBox 等）の背面に左右ペインの背景と枠を描画する
        graphics.fill(leftX, leftY, leftX + leftW, leftY + leftH, COLOR_LEFT_BG);
        drawBorder(graphics, leftX, leftY, leftW, leftH, COLOR_BORDER);
        graphics.fill(rightX, rightY, rightX + rightW, rightY + rightH, COLOR_PANEL_BG);
        drawBorder(graphics, rightX, rightY, rightW, rightH, COLOR_BORDER);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        renderLeftPane(graphics, font, mouseX, mouseY);
        renderRightPane(graphics, font, mouseX, mouseY);
    }

    private void renderLeftPane(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        aimedBannerHit = null;
        categoryHits.clear();
        entryHits.clear();

        int innerX = leftX + 4;
        int innerW = Math.max(40, leftW - 8);
        int cursorY = leftY + 4 + SEARCH_HEIGHT + 4;

        // 照準中の設備クイック表示バナー
        GuideEntry aimed = aimedEntryId != null ? GuideRegistry.findById(aimedEntryId) : null;
        if (aimed != null) {
            int bannerH = 16;
            boolean hovered = mouseX >= innerX && mouseX <= innerX + innerW
                    && mouseY >= cursorY && mouseY <= cursorY + bannerH;
            boolean isSelected = aimed.id().equals(selectedEntryId);
            int bg = isSelected ? 0xFF1F4730 : (hovered ? 0xFF1B3C2A : COLOR_PLACEMENT_BG);
            int border = hovered || isSelected ? COLOR_UNLOCKED_TEXT : COLOR_PLACEMENT_BORDER;
            graphics.fill(innerX, cursorY, innerX + innerW, cursorY + bannerH, bg);
            drawBorder(graphics, innerX, cursorY, innerW, bannerH, border);
            Component label = Component.translatable("terminal.ashen_frontier.guide.aimed",
                    Component.translatable(aimed.titleKey()));
            String trimmed = ellipsize(font, label.getString(), innerW - 8);
            graphics.drawString(font, trimmed, innerX + 4, cursorY + 4, COLOR_UNLOCKED_TEXT, false);
            aimedBannerHit = new ClickRect(innerX, cursorY, innerW, bannerH);
            cursorY += bannerH + 4;
        }

        // 分野フィルタチップ
        List<String> categories = new ArrayList<>();
        categories.add(null); // すべて
        categories.addAll(GuideRegistry.categories());
        int chipX = innerX;
        for (String cat : categories) {
            Component label = cat == null
                    ? Component.translatable("terminal.ashen_frontier.guide.filter.all")
                    : Component.translatable("guide_category.ashen_frontier." + cat);
            int chipW = Math.min(innerW, font.width(label) + 8);
            if (chipX + chipW > innerX + innerW && chipX > innerX) {
                chipX = innerX;
                cursorY += CHIP_HEIGHT + 2;
            }
            boolean active = (cat == null && activeCategory == null) || (cat != null && cat.equals(activeCategory));
            boolean hovered = mouseX >= chipX && mouseX <= chipX + chipW
                    && mouseY >= cursorY && mouseY <= cursorY + CHIP_HEIGHT;
            int bg = active ? 0xFF214A70 : (hovered ? 0xFF263244 : 0xFF1A222E);
            int border = active ? COLOR_SELECTED_RING : (hovered ? 0xFF567498 : COLOR_BORDER);
            graphics.fill(chipX, cursorY, chipX + chipW, cursorY + CHIP_HEIGHT, bg);
            drawBorder(graphics, chipX, cursorY, chipW, CHIP_HEIGHT, border);
            String trimmed = ellipsize(font, label.getString(), chipW - 6);
            graphics.drawString(font, trimmed, chipX + 4, cursorY + 3,
                    active ? COLOR_TEXT_PRIMARY : COLOR_TEXT_MUTED, false);
            categoryHits.add(new CategoryHit(cat, new ClickRect(chipX, cursorY, chipW, CHIP_HEIGHT)));
            chipX += chipW + 3;
        }
        cursorY += CHIP_HEIGHT + 4;

        graphics.hLine(innerX, innerX + innerW, cursorY, COLOR_BORDER);
        cursorY += 3;

        // 項目一覧（スクロール領域）
        listTopY = cursorY;
        listBottomY = leftY + leftH - 3;
        int viewH = Math.max(10, listBottomY - listTopY);
        int listW = innerW - 4;

        graphics.enableScissor(leftX + 1, listTopY, leftX + leftW - 1, listBottomY);
        if (filteredEntries.isEmpty()) {
            drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.guide.empty"),
                    innerX + 2, listTopY + 6, listW, COLOR_TEXT_MUTED);
            listContentHeight = 20;
        } else {
            int rowY = listTopY - (int) Math.round(listScroll);
            int startY = rowY;
            for (GuideEntry entry : filteredEntries) {
                if (rowY + ROW_HEIGHT >= listTopY && rowY <= listBottomY) {
                    boolean selected = entry.id().equals(selectedEntryId);
                    boolean hovered = mouseX >= innerX && mouseX <= innerX + listW
                            && mouseY >= Math.max(rowY, listTopY) && mouseY <= Math.min(rowY + ROW_HEIGHT, listBottomY);
                    int bg = selected ? 0xFF1E3E5C : (hovered ? 0xFF222D3D : 0xFF171E29);
                    int border = selected ? COLOR_SELECTED_RING : (hovered ? 0xFF4F6B8C : 0xFF283242);
                    graphics.fill(innerX, rowY, innerX + listW, rowY + ROW_HEIGHT, bg);
                    drawBorder(graphics, innerX, rowY, listW, ROW_HEIGHT, border);
                    graphics.renderFakeItem(iconFor(entry), innerX + 2, rowY + 2);
                    String title = Component.translatable(entry.titleKey()).getString();
                    String trimmed = ellipsize(font, title, Math.max(16, listW - 24));
                    graphics.drawString(font, trimmed, innerX + 21, rowY + 6,
                            selected ? COLOR_TEXT_PRIMARY : 0xFFD4DEEC, false);
                    if (entry.id().equals(aimedEntryId)) {
                        graphics.fill(innerX + 1, rowY + 1, innerX + 3, rowY + ROW_HEIGHT - 1, COLOR_UNLOCKED_TEXT);
                    }
                    entryHits.add(new EntryHit(entry.id(), new ClickRect(innerX, rowY, listW, ROW_HEIGHT)));
                }
                rowY += ROW_HEIGHT + 2;
            }
            listContentHeight = Math.max(0, rowY - startY);
        }
        double maxListScroll = Math.max(0, listContentHeight - viewH);
        listScroll = Mth.clamp(listScroll, 0, maxListScroll);
        graphics.disableScissor();

        if (maxListScroll > 0) {
            drawScrollbar(graphics, leftX + leftW - 4, listTopY, viewH, listContentHeight, listScroll, maxListScroll);
        }
    }

    private void renderRightPane(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        researchJumpHit = null;

        GuideEntry entry = selectedEntryId != null ? GuideRegistry.findById(selectedEntryId) : null;
        if (entry == null) {
            graphics.drawCenteredString(font, Component.translatable("terminal.ashen_frontier.guide.select_prompt"),
                    rightX + rightW / 2, rightY + rightH / 2 - 4, COLOR_TEXT_MUTED);
            return;
        }

        int pad = 6;
        int innerX = rightX + pad;
        int innerW = Math.max(60, rightW - pad * 2 - 4);
        int clipTop = rightY + 1;
        int clipBottom = rightY + rightH - 1;

        graphics.enableScissor(rightX + 1, clipTop, rightX + rightW - 1, clipBottom);
        int cursorY = rightY + pad - (int) Math.round(detailScroll);
        int startY = cursorY;

        // 1. ヘッダー（アイコン + タイトル + 関連研究ジャンプボタン）
        ResearchDefinitionsUpdate.Definition linkedResearch = findResearchDefinition(entry.research());
        int jumpBtnW = 0;
        int jumpBtnH = 16;
        if (linkedResearch != null) {
            Component jumpLabel = Component.translatable("terminal.ashen_frontier.guide.open_research");
            jumpBtnW = Math.min(Math.max(58, font.width(jumpLabel) + 10), Math.max(58, innerW / 3));
            int btnX = innerX + innerW - jumpBtnW;
            int btnY = cursorY + 2;
            boolean hovered = mouseX >= btnX && mouseX <= btnX + jumpBtnW
                    && mouseY >= btnY && mouseY <= btnY + jumpBtnH
                    && mouseY >= clipTop && mouseY < clipBottom;
            graphics.fill(btnX, btnY, btnX + jumpBtnW, btnY + jumpBtnH, hovered ? 0xFF28557F : 0xFF1E3E5C);
            drawBorder(graphics, btnX, btnY, jumpBtnW, jumpBtnH, hovered ? COLOR_SELECTED_RING : 0xFF4B77A3);
            String trimmedBtn = ellipsize(font, jumpLabel.getString(), jumpBtnW - 6);
            int tw = font.width(trimmedBtn);
            graphics.drawString(font, trimmedBtn, btnX + (jumpBtnW - tw) / 2, btnY + 4, COLOR_TEXT_PRIMARY, false);
            researchJumpHit = new ClickRect(btnX, btnY, jumpBtnW, jumpBtnH);
        }

        // アイコン枠
        graphics.fill(innerX, cursorY, innerX + 22, cursorY + 22, 0xFF1D2736);
        drawBorder(graphics, innerX, cursorY, 22, 22, COLOR_BORDER);
        graphics.renderFakeItem(iconFor(entry), innerX + 3, cursorY + 3);

        int titleX = innerX + 27;
        int titleMaxW = Math.max(40, innerW - 27 - (jumpBtnW > 0 ? jumpBtnW + 4 : 0));
        int titleBottom = drawWrapped(graphics, font, Component.translatable(entry.titleKey()),
                titleX, cursorY + 1, titleMaxW, COLOR_TEXT_PRIMARY);

        if (linkedResearch != null) {
            boolean unlocked = ResearchProgressUpdate.isClientUnlocked(ResourceLocation.parse(linkedResearch.id()));
            Component researchLine = Component.translatable(
                    unlocked ? "terminal.ashen_frontier.guide.research_unlocked"
                            : "terminal.ashen_frontier.guide.research_locked",
                    Component.translatable(linkedResearch.name()));
            titleBottom = drawWrapped(graphics, font, researchLine,
                    titleX, titleBottom + 1, titleMaxW, unlocked ? COLOR_UNLOCKED_TEXT : COLOR_AVAILABLE_TEXT);
        }
        cursorY = Math.max(cursorY + 24, titleBottom + 2);

        if (entry.summaryKey() != null) {
            cursorY = drawWrapped(graphics, font, Component.translatable(entry.summaryKey()),
                    innerX, cursorY, innerW, COLOR_TEXT_MUTED) + 2;
        }

        graphics.hLine(innerX, innerX + innerW, cursorY, COLOR_BORDER);
        cursorY += 5;

        // 2. 設置・環境条件ボックス
        if (entry.placementKey() != null) {
            Component label = Component.translatable("terminal.ashen_frontier.guide.section.placement");
            List<FormattedCharSequence> body = font.split(Component.translatable(entry.placementKey()),
                    Math.max(30, innerW - 8));
            int boxH = 12 + body.size() * 10 + 5;
            graphics.fill(innerX, cursorY, innerX + innerW, cursorY + boxH, COLOR_PLACEMENT_BG);
            drawBorder(graphics, innerX, cursorY, innerW, boxH, COLOR_PLACEMENT_BORDER);
            graphics.drawString(font, label, innerX + 4, cursorY + 3, COLOR_UNLOCKED_TEXT, false);
            int by = cursorY + 14;
            for (FormattedCharSequence line : body) {
                graphics.drawString(font, line, innerX + 4, by, COLOR_TEXT_PRIMARY, false);
                by += 10;
            }
            cursorY += boxH + 5;
        }

        // 3. 操作手順一覧（何を持って・どこを・どうすると・何が起きるか）
        if (!entry.steps().isEmpty()) {
            cursorY = drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.guide.section.steps"),
                    innerX, cursorY, innerW, COLOR_SECTION_HEADER) + 3;

            int stepIndex = 1;
            for (GuideEntry.Step step : entry.steps()) {
                Component holdLine = Component.translatable("terminal.ashen_frontier.guide.step_hold",
                        stepIndex, Component.translatable(step.holdKey()));
                Component actionLine = Component.translatable("terminal.ashen_frontier.guide.step_target_action",
                        Component.translatable(step.targetKey()),
                        Component.translatable(step.actionKey()));
                Component resultLine = Component.translatable("terminal.ashen_frontier.guide.step_result",
                        Component.translatable(step.resultKey()));

                int textW = Math.max(30, innerW - 8);
                List<FormattedCharSequence> holdLines = font.split(holdLine, textW);
                List<FormattedCharSequence> actionLines = font.split(actionLine, textW);
                List<FormattedCharSequence> resultLines = font.split(resultLine, textW);
                int cardH = (holdLines.size() + actionLines.size() + resultLines.size()) * 10 + 8;

                graphics.fill(innerX, cursorY, innerX + innerW, cursorY + cardH, COLOR_STEP_BG);
                drawBorder(graphics, innerX, cursorY, innerW, cardH, COLOR_STEP_BORDER);
                int cy = cursorY + 4;
                for (var line : holdLines) {
                    graphics.drawString(font, line, innerX + 4, cy, COLOR_TEXT_PRIMARY, false);
                    cy += 10;
                }
                for (var line : actionLines) {
                    graphics.drawString(font, line, innerX + 4, cy, COLOR_STEP_META, false);
                    cy += 10;
                }
                for (var line : resultLines) {
                    graphics.drawString(font, line, innerX + 4, cy, 0xFFE8D8B0, false);
                    cy += 10;
                }
                cursorY += cardH + 3;
                stepIndex++;
            }
            cursorY += 2;
        }

        // 4. よくある詰まり箇所・停止時の対処
        if (!entry.troubleshootingKeys().isEmpty()) {
            cursorY = drawWrapped(graphics, font,
                    Component.translatable("terminal.ashen_frontier.guide.section.troubleshooting"),
                    innerX, cursorY, innerW, COLOR_AVAILABLE_TEXT) + 3;

            int textW = Math.max(30, innerW - 8);
            List<List<FormattedCharSequence>> blocks = new ArrayList<>();
            int totalLines = 0;
            for (String troubleKey : entry.troubleshootingKeys()) {
                Component bullet = Component.literal("・").append(Component.translatable(troubleKey));
                List<FormattedCharSequence> lines = font.split(bullet, textW);
                blocks.add(lines);
                totalLines += lines.size();
            }
            int boxH = totalLines * 10 + Math.max(0, blocks.size() - 1) * 2 + 8;
            graphics.fill(innerX, cursorY, innerX + innerW, cursorY + boxH, COLOR_TROUBLE_BG);
            drawBorder(graphics, innerX, cursorY, innerW, boxH, COLOR_TROUBLE_BORDER);
            int ty = cursorY + 4;
            for (List<FormattedCharSequence> lines : blocks) {
                for (var line : lines) {
                    graphics.drawString(font, line, innerX + 4, ty, 0xFFF2DFC0, false);
                    ty += 10;
                }
                ty += 2;
            }
            cursorY += boxH + 4;
        }

        detailContentHeight = (cursorY - startY) + pad;
        double maxScroll = Math.max(0, detailContentHeight - rightH);
        detailScroll = Mth.clamp(detailScroll, 0, maxScroll);
        graphics.disableScissor();

        if (maxScroll > 0) {
            drawScrollbar(graphics, rightX + rightW - 4, rightY + 3, rightH - 6,
                    detailContentHeight, detailScroll, maxScroll);
        }
    }

    private static ResearchDefinitionsUpdate.Definition findResearchDefinition(String researchId) {
        if (researchId == null || researchId.isBlank()) return null;
        for (var def : ResearchDefinitionsUpdate.clientDefinitions()) {
            if (def.id().equals(researchId)) return def;
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (searchBox != null && !searchBox.isMouseOver(mouseX, mouseY)) {
            searchBox.setFocused(false);
        }
        if (button != 0) return false;
        if (aimedBannerHit != null && aimedBannerHit.contains(mouseX, mouseY) && aimedEntryId != null) {
            selectedEntryId = aimedEntryId;
            detailScroll = 0;
            return true;
        }
        for (CategoryHit hit : categoryHits) {
            if (hit.rect().contains(mouseX, mouseY)) {
                activeCategory = hit.category();
                listScroll = 0;
                rebuildFilteredList();
                return true;
            }
        }
        if (mouseY >= listTopY && mouseY <= listBottomY) {
            for (EntryHit hit : entryHits) {
                if (hit.rect().contains(mouseX, mouseY)) {
                    selectedEntryId = hit.entryId();
                    detailScroll = 0;
                    return true;
                }
            }
        }
        if (researchJumpHit != null
                && mouseY >= rightY + 1 && mouseY < rightY + rightH - 1
                && researchJumpHit.contains(mouseX, mouseY)) {
            GuideEntry current = selectedEntryId != null ? GuideRegistry.findById(selectedEntryId) : null;
            if (current != null && current.research() != null) {
                return screen.openResearch(current.research());
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= leftX && mouseX < leftX + leftW && mouseY >= listTopY && mouseY <= listBottomY) {
            int viewH = Math.max(10, listBottomY - listTopY);
            double maxScroll = Math.max(0, listContentHeight - viewH);
            listScroll = Mth.clamp(listScroll - scrollY * 18.0, 0, maxScroll);
            return true;
        }
        if (mouseX >= rightX && mouseX < rightX + rightW && mouseY >= rightY && mouseY < rightY + rightH) {
            double maxScroll = Math.max(0, detailContentHeight - rightH);
            detailScroll = Mth.clamp(detailScroll - scrollY * 18.0, 0, maxScroll);
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // 検索欄入力中は R キーで端末画面が閉じないように入力を消費する
        if (searchBox != null && searchBox.isFocused()) {
            if (searchBox.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
            if (TerminalClient.OPEN.matches(keyCode, scanCode)) {
                return true;
            }
        }
        return false;
    }

    private static int drawWrapped(GuiGraphics graphics, Font font, Component text,
                                   int x, int y, int maxWidth, int color) {
        return TerminalUiHelper.drawWrapped(graphics, font, text, x, y, maxWidth, color);
    }

    private static String ellipsize(Font font, String text, int maxWidth) {
        return TerminalUiHelper.ellipsize(font, text, maxWidth);
    }

    private static void drawBorder(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        TerminalUiHelper.drawBorder(graphics, x, y, w, h, color);
    }

    private static void drawScrollbar(GuiGraphics graphics, int barX, int trackY, int trackH,
                                      int contentH, double scroll, double maxScroll) {
        int thumbH = Math.max(14, (int) Math.round((double) trackH * trackH / Math.max(1, contentH)));
        int thumbY = trackY + (int) Math.round((scroll / maxScroll) * Math.max(0, trackH - thumbH));
        graphics.fill(barX, trackY, barX + 2, trackY + trackH, 0xFF202A38);
        graphics.fill(barX, thumbY, barX + 2, thumbY + thumbH, 0xFF6B84A6);
    }
}
