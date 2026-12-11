package io.github.rs0325.ashenfrontier.core.terminal;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 個人端末（{@link TerminalScreen}）の上部タブ登録とタブ間連携フックを管理する。
 * {@code status}・{@code research}・後続の {@code guide}・#251 の {@code equipment}・{@code modules} が
 * 競合せず共存できる共通入口を提供する。
 */
public final class TerminalTabs {
    public static final String STATUS = "status";
    public static final String RESEARCH = "research";
    public static final String GUIDE = "guide";
    public static final String EQUIPMENT = "equipment";
    public static final String MODULES = "modules";

    private static final Map<String, TabRegistration> REGISTRY = new LinkedHashMap<>();
    private static BiPredicate<TerminalScreen, ItemStack> guideOpener;

    private TerminalTabs() {}

    /** 個人端末タブの登録情報。 */
    public record TabRegistration(String id, int order, Supplier<Component> label,
                                  Function<TerminalScreen, TabView> factory) {}

    /** 個人端末内の1タブ分の表示・入力ハンドラ。 */
    public interface TabView {
        void init(int x, int y, int width, int height, Consumer<AbstractWidget> addWidget);
        default void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {}
        void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick);
        default void onTick() {}
        default boolean mouseClicked(double mouseX, double mouseY, int button) { return false; }
        default boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) { return false; }
        default boolean mouseReleased(double mouseX, double mouseY, int button) { return false; }
        default boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) { return false; }
        default boolean keyPressed(int keyCode, int scanCode, int modifiers) { return false; }
    }

    /** タブを登録または同一IDで上書きする。表示順は {@code order} 昇順。 */
    public static void register(TabRegistration registration) {
        synchronized (REGISTRY) {
            REGISTRY.put(registration.id(), registration);
        }
    }

    /** 未登録の場合のみタブを登録する。標準タブの遅延登録で外部モジュールの上書きを潰さないために使う。 */
    public static void registerIfAbsent(TabRegistration registration) {
        synchronized (REGISTRY) {
            REGISTRY.putIfAbsent(registration.id(), registration);
        }
    }

    /** 登録済みタブを表示順で返す。 */
    public static List<TabRegistration> all() {
        synchronized (REGISTRY) {
            return REGISTRY.values().stream()
                    .sorted(Comparator.comparingInt(TabRegistration::order).thenComparing(TabRegistration::id))
                    .toList();
        }
    }

    /** 後続の手引きタブ遷移フックを登録する。 */
    public static void setGuideOpener(BiPredicate<TerminalScreen, ItemStack> opener) {
        guideOpener = opener;
    }

    /** 登録済み手引きタブへ指定アイテムのページ遷移を試みる。 */
    public static boolean openGuide(TerminalScreen screen, ItemStack stack) {
        BiPredicate<TerminalScreen, ItemStack> opener = guideOpener;
        return opener != null && stack != null && !stack.isEmpty() && opener.test(screen, stack);
    }
}
