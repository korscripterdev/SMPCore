package team.korscripterdev.smpcore.dialog;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import team.korscripterdev.smpcore.localization.Messages;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Builders for the dialogs SMPCore shows. Button callbacks always run on the main thread, and only for
 * the player the dialog was shown to.
 */
public final class Dialogs {

    public static final int BUTTON_WIDTH = 200;

    private final Plugin plugin;
    private final Messages messages;
    private volatile Duration callbackLifetime = Duration.ofMinutes(10);

    public Dialogs(Plugin plugin, Messages messages) {
        this.plugin = plugin;
        this.messages = messages;
    }

    public void callbackLifetime(Duration lifetime) {
        this.callbackLifetime = lifetime;
    }

    public Messages messages() {
        return messages;
    }

    public ActionButton button(Player owner, Component label, Component tooltip, Consumer<Player> onClick) {
        return ActionButton.builder(label)
                .tooltip(tooltip)
                .width(BUTTON_WIDTH)
                .action(callback(owner, (view, player) -> onClick.accept(player)))
                .build();
    }

    public DialogAction callback(Player owner, BiConsumer<io.papermc.paper.dialog.DialogResponseView, Player> action) {
        return DialogAction.customClick((view, audience) -> {
            if (!(audience instanceof Player player) || !player.getUniqueId().equals(owner.getUniqueId())) {
                return;
            }
            if (Bukkit.isPrimaryThread()) {
                action.accept(view, player);
            } else {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        action.accept(view, player);
                    }
                });
            }
        }, ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).lifetime(callbackLifetime).build());
    }

    /** A list of buttons in columns with a close button at the bottom. */
    public void showMenu(Player player, Component title, List<Component> body, List<ActionButton> buttons, int columns) {
        List<DialogBody> bodies = new ArrayList<>();
        for (Component line : body) {
            bodies.add(DialogBody.plainMessage(line));
        }
        ActionButton close = ActionButton.builder(messages.render(player, "menu.close")).width(BUTTON_WIDTH).build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(true).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).body(bodies).build())
                .type(DialogType.multiAction(buttons.isEmpty() ? List.of(close) : buttons, close, Math.max(1, columns))));
        player.showDialog(dialog);
    }

    /**
     * A form with inputs and Save and Back buttons. {@code onSave} receives the submitted values; it runs at
     * most once per form shown, so a double click cannot save twice.
     */
    public void form(Player player, Component title, List<Component> body, List<DialogInput> inputs,
                     BiConsumer<io.papermc.paper.dialog.DialogResponseView, Player> onSave, Consumer<Player> onBack) {
        List<DialogBody> bodies = body.stream().map(line -> (DialogBody) DialogBody.plainMessage(line)).toList();
        java.util.concurrent.atomic.AtomicBoolean saved = new java.util.concurrent.atomic.AtomicBoolean();
        ActionButton save = ActionButton.builder(messages.render(player, "menu.save")).width(120)
                .action(callback(player, (view, p) -> {
                    if (saved.compareAndSet(false, true)) {
                        onSave.accept(view, p);
                    }
                })).build();
        ActionButton back = ActionButton.builder(messages.render(player, "menu.back")).width(120)
                .action(callback(player, (view, p) -> onBack.accept(p))).build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(true).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).body(bodies).inputs(inputs).build())
                .type(DialogType.confirmation(save, back)));
        player.showDialog(dialog);
    }

    public void notice(Player player, Component title, List<Component> body) {
        List<DialogBody> bodies = body.stream().map(line -> (DialogBody) DialogBody.plainMessage(line)).toList();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(true).body(bodies).build())
                .type(DialogType.notice()));
        player.showDialog(dialog);
    }

    public void confirm(Player player, Component title, List<Component> body, Consumer<Player> onConfirm) {
        List<DialogBody> bodies = body.stream().map(line -> (DialogBody) DialogBody.plainMessage(line)).toList();
        // A double click or a resent packet must not run a payment or deletion twice.
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        ActionButton yes = ActionButton.builder(messages.render(player, "menu.confirm")).width(120)
                .action(callback(player, (view, p) -> {
                    if (done.compareAndSet(false, true)) {
                        onConfirm.accept(p);
                    }
                })).build();
        ActionButton no = ActionButton.builder(messages.render(player, "menu.cancel")).width(120).build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(true).body(bodies).build())
                .type(DialogType.confirmation(yes, no)));
        player.showDialog(dialog);
    }

    /** Asks for one line of text. The callback receives the trimmed value; empty input is passed through. */
    public void textInput(Player player, Component title, Component label, String initial, int maxLength,
                          Consumer<String> onSubmit) {
        DialogInput input = DialogInput.text("value", label).initial(initial == null ? "" : initial)
                .maxLength(Math.max(1, maxLength)).width(BUTTON_WIDTH + 100).build();
        ActionButton submit = ActionButton.builder(messages.render(player, "menu.confirm")).width(120)
                .action(callback(player, (view, p) -> {
                    String value = view.getText("value");
                    onSubmit.accept(value == null ? "" : value.trim());
                })).build();
        ActionButton cancel = ActionButton.builder(messages.render(player, "menu.cancel")).width(120).build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(title).canCloseWithEscape(true).inputs(List.of(input)).build())
                .type(DialogType.confirmation(submit, cancel)));
        player.showDialog(dialog);
    }
}
