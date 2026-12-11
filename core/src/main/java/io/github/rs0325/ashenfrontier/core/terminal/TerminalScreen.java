package io.github.rs0325.ashenfrontier.core.terminal;

import io.github.rs0325.ashenfrontier.core.guide.GuideEntry;
import io.github.rs0325.ashenfrontier.core.guide.GuideRegistry;
import io.github.rs0325.ashenfrontier.core.research.ResearchUiMetrics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** 個人端末画面。レスポンシブ大画面枠と拡張可能な共通タブ登録構造を持つ。 */
public final class TerminalScreen extends Screen {
    private static final int COLOR_FRAME_BG = 0xEE0F141D;
    private static final int COLOR_FRAME_BORDER = 0xFF42526B;
    private static final int COLOR_HEADER_LINE = 0xFF2A3648;
    private static final int COLOR_TEXT_TITLE = 0xFFF2F6FC;
    private static final int COLOR_TEXT_HINT = 0xFF93A3BA;

    private static String lastSelectedTabId = TerminalTabs.STATUS;
    private static boolean defaultsRegistered;

    private final Map<String, TerminalTabs.TabView> views = new HashMap<>();
    private String activeTabId;
    private TerminalTabs.TabView activeView;
    private ResearchUiMetrics.PanelBounds panel;

    public TerminalScreen() {
        this(null);
    }

    public TerminalScreen(String initialTabId) {
        super(Component.translatable("terminal.ashen_frontier.title"));
        ensureDefaultTabsRegistered();
        this.activeTabId = initialTabId != null ? initialTabId : lastSelectedTabId;
    }

    private static void ensureDefaultTabsRegistered() {
        if (defaultsRegistered) return;
        defaultsRegistered = true;
        TerminalTabs.registerIfAbsent(new TerminalTabs.TabRegistration(
                TerminalTabs.STATUS, 0,
                () -> Component.translatable("terminal.ashen_frontier.tab.status"),
                StatusTabView::new));
        TerminalTabs.registerIfAbsent(new TerminalTabs.TabRegistration(
                TerminalTabs.RESEARCH, 10,
                () -> Component.translatable("terminal.ashen_frontier.tab.research"),
                ResearchTabView::new));
        TerminalTabs.registerIfAbsent(new TerminalTabs.TabRegistration(
                TerminalTabs.GUIDE, 20,
                () -> Component.translatable("terminal.ashen_frontier.tab.guide"),
                GuideTabView::new));
        TerminalTabs.registerIfAbsent(new TerminalTabs.TabRegistration(
                TerminalTabs.MODULES, 40,
                () -> Component.translatable("terminal.ashen_frontier.tab.modules"),
                ModulesTabView::new));
        TerminalTabs.setGuideOpener((screen, stack) -> {
            GuideEntry entry = GuideRegistry.findByStack(stack);
            if (entry == null) return false;
            return screen.openGuideEntry(entry.id());
        });
    }

    /** 指定タブへ切り替えて再描画する。外部タブ連携（手引き・装備等）からも呼べる。 */
    public void selectTab(String tabId) {
        if (tabId == null) return;
        this.activeTabId = tabId;
        lastSelectedTabId = tabId;
        rebuildCurrentTab();
    }

    /** 手引きタブへ切り替えて指定エントリを選択する。 */
    public boolean openGuideEntry(String entryId) {
        if (entryId == null || GuideRegistry.findById(entryId) == null) return false;
        this.activeTabId = TerminalTabs.GUIDE;
        lastSelectedTabId = TerminalTabs.GUIDE;
        rebuildCurrentTab();
        if (activeView instanceof GuideTabView guideView) {
            guideView.selectEntry(entryId);
            return true;
        }
        return false;
    }

    /** 研究タブへ切り替えて指定研究ノードへフォーカス移動する。 */
    public boolean openResearch(String researchId) {
        if (researchId == null || researchId.isBlank()) return false;
        this.activeTabId = TerminalTabs.RESEARCH;
        lastSelectedTabId = TerminalTabs.RESEARCH;
        rebuildCurrentTab();
        if (activeView instanceof ResearchTabView researchView) {
            researchView.focusResearch(researchId);
            return true;
        }
        return false;
    }

    /** 現在表示中のタブのウィジェットを再構築する。 */
    public void rebuildCurrentTab() {
        clearWidgets();
        init();
    }

    public void refreshModules() {
        if (activeView instanceof ModulesTabView modulesView) {
            modulesView.refreshIfChanged();
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (activeView != null) {
            activeView.onTick();
        }
    }

    @Override
    protected void init() {
        ensureDefaultTabsRegistered();
        panel = ResearchUiMetrics.computePanel(width, height);

        List<TerminalTabs.TabRegistration> tabs = TerminalTabs.all();
        if (tabs.isEmpty()) return;

        TerminalTabs.TabRegistration selected = tabs.stream()
                .filter(tab -> tab.id().equals(activeTabId))
                .findFirst()
                .orElse(tabs.getFirst());
        activeTabId = selected.id();
        lastSelectedTabId = activeTabId;

        ResearchUiMetrics.TabSlot[] slots = ResearchUiMetrics.computeTabSlots(
                panel.innerX(), panel.innerWidth(), tabs.size());
        for (int i = 0; i < tabs.size(); i++) {
            TerminalTabs.TabRegistration reg = tabs.get(i);
            Button tabBtn = Button.builder(reg.label().get(), button -> selectTab(reg.id()))
                    .bounds(slots[i].x(), panel.tabY(), slots[i].width(), ResearchUiMetrics.TAB_HEIGHT).build();
            tabBtn.active = !reg.id().equals(activeTabId);
            addRenderableWidget(tabBtn);
        }

        activeView = views.computeIfAbsent(selected.id(), id -> selected.factory().apply(this));
        activeView.init(panel.innerX(), panel.contentY(), panel.innerWidth(), panel.contentHeight(),
                this::addRenderableWidget);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        if (panel == null) return;
        int panelLeft = panel.left();
        int panelTop = panel.top();
        int panelWidth = panel.width();
        int panelHeight = panel.height();

        // 大画面枠
        graphics.fill(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight, COLOR_FRAME_BG);
        graphics.hLine(panelLeft, panelLeft + panelWidth - 1, panelTop, COLOR_FRAME_BORDER);
        graphics.hLine(panelLeft, panelLeft + panelWidth - 1, panelTop + panelHeight - 1, COLOR_FRAME_BORDER);
        graphics.vLine(panelLeft, panelTop, panelTop + panelHeight - 1, COLOR_FRAME_BORDER);
        graphics.vLine(panelLeft + panelWidth - 1, panelTop, panelTop + panelHeight - 1, COLOR_FRAME_BORDER);

        // ヘッダー行（閉じるキーは現在のキー割当てに追従）
        int headerY = panelTop + ResearchUiMetrics.OUTER_PADDING + 2;
        Component closeHint = Component.translatable("terminal.ashen_frontier.close_hint",
                TerminalClient.OPEN.getTranslatedKeyMessage());
        int hintW = font.width(closeHint);
        int maxTitleW = Math.max(40, panel.innerWidth() - hintW - 8);
        String trimmedTitle = font.plainSubstrByWidth(title.getString(), maxTitleW);
        graphics.drawString(font, trimmedTitle, panel.innerX(), headerY, COLOR_TEXT_TITLE, false);
        graphics.drawString(font, closeHint,
                panel.innerX() + panel.innerWidth() - hintW, headerY, COLOR_TEXT_HINT, false);
        graphics.hLine(panel.innerX(), panel.innerX() + panel.innerWidth(),
                panelTop + ResearchUiMetrics.OUTER_PADDING + ResearchUiMetrics.HEADER_HEIGHT - 3, COLOR_HEADER_LINE);
        if (activeView != null) {
            activeView.renderBackground(graphics, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (activeView != null) {
            activeView.render(graphics, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        setFocused(null);
        return activeView != null && activeView.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (super.mouseDragged(mouseX, mouseY, button, dragX, dragY)) return true;
        return activeView != null && activeView.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (super.mouseReleased(mouseX, mouseY, button)) return true;
        return activeView != null && activeView.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)) return true;
        return activeView != null && activeView.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (activeView != null && activeView.keyPressed(keyCode, scanCode, modifiers)) return true;
        if (super.keyPressed(keyCode, scanCode, modifiers)) return true;
        if (TerminalClient.OPEN.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final class StatusTabView implements TerminalTabs.TabView {
        private final TerminalScreen screen;
        private int x;
        private int y;

        StatusTabView(TerminalScreen screen) {
            this.screen = screen;
        }

        @Override
        public void init(int x, int y, int width, int height, Consumer<AbstractWidget> addWidget) {
            this.x = x;
            this.y = y;
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.drawString(screen.font, Component.translatable("terminal.ashen_frontier.status.empty"),
                    x + 4, y + 6, 0xFFE2E8F0, false);
        }
    }

    private static final class ModulesTabView implements TerminalTabs.TabView {
        private final TerminalScreen screen;
        private Set<ResourceLocation> shownModules = Set.of();
        private int x;
        private int y;

        ModulesTabView(TerminalScreen screen) {
            this.screen = screen;
        }

        @Override
        public void init(int x, int y, int width, int height, Consumer<AbstractWidget> addWidget) {
            this.x = x;
            this.y = y;
            this.shownModules = TerminalModulesUpdate.installedModules();
            int row = 0;
            for (var module : TerminalModules.all().values()) {
                int rowY = y + row++ * 24;
                boolean installed = TerminalModulesUpdate.isInstalled(module.id());
                Component action = Component.translatable(installed ? "terminal.ashen_frontier.remove"
                        : "terminal.ashen_frontier.insert");
                Component label = Component.literal(module.id().toString() + ": ").append(action);
                addWidget.accept(Button.builder(label, button ->
                        PacketDistributor.sendToServer(new TerminalModuleAction(module.id(), !installed)))
                        .bounds(x, rowY, Math.min(340, width), 20).build());
            }
        }

        @Override
        public void onTick() {
            refreshIfChanged();
        }

        void refreshIfChanged() {
            Set<ResourceLocation> current = TerminalModulesUpdate.installedModules();
            if (!shownModules.equals(current)) {
                shownModules = current;
                screen.rebuildCurrentTab();
            }
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            if (TerminalModules.all().isEmpty()) {
                graphics.drawString(screen.font, Component.translatable("terminal.ashen_frontier.modules.empty"),
                        x + 4, y + 6, 0xFFE2E8F0, false);
            }
        }
    }
}
