package net.kebabrepublic.passport.dialog;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kebabrepublic.passport.config.Messages;
import net.kebabrepublic.passport.config.PluginConfig;
import net.kebabrepublic.passport.model.Application;
import net.kebabrepublic.passport.util.Dates;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** The native in-game application form (Paper Dialog API). */
public final class ApplicationDialog {

    /** Values submitted by the player, still unvalidated. */
    public record Submission(String birthDate, String gender, String city) {
    }

    private ApplicationDialog() {
    }

    public static void open(Player player, PluginConfig cfg, Messages msg, Application existing,
                            BiConsumer<Player, Submission> onSubmit) {
        List<SingleOptionDialogInput.OptionEntry> genders = new ArrayList<>();
        boolean first = true;
        for (PluginConfig.Gender g : cfg.genders.values()) {
            boolean initial = existing != null ? g.id().equals(existing.gender()) : first;
            genders.add(SingleOptionDialogInput.OptionEntry.create(g.id(), Component.text(g.ru() + " / " + g.en()), initial));
            first = false;
        }
        List<SingleOptionDialogInput.OptionEntry> cities = new ArrayList<>();
        first = true;
        for (PluginConfig.Territory t : cfg.cities()) {
            boolean initial = existing != null ? t.id().equals(existing.city()) : first;
            cities.add(SingleOptionDialogInput.OptionEntry.create(t.id(), Component.text(t.label()), initial));
            first = false;
        }
        // Exactly one entry may be initially selected; fix up if the stored value no longer exists.
        ensureOneInitial(genders);
        ensureOneInitial(cities);

        DialogInput birth = DialogInput.text("birth", msg.get("dialog.birth-label"))
                .initial(existing != null ? Dates.format(existing.birthDate()) : "")
                .maxLength(10)
                .width(200)
                .build();
        DialogInput gender = DialogInput.singleOption("gender", msg.get("dialog.gender-label"), genders)
                .width(200)
                .build();
        DialogInput city = DialogInput.singleOption("city", msg.get("dialog.city-label"), cities)
                .width(200)
                .build();

        ClickCallback.Options once = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(15)).build();
        ActionButton submit = ActionButton.create(msg.get("dialog.submit"), msg.get("dialog.submit-tooltip"), 150,
                DialogAction.customClick((DialogResponseView view, Audience audience) -> {
                    if (audience instanceof Player p) {
                        onSubmit.accept(p, new Submission(
                                nz(view.getText("birth")), nz(view.getText("gender")), nz(view.getText("city"))));
                    }
                }, once));
        ActionButton cancel = ActionButton.create(msg.get("dialog.cancel"), null, 150, null);

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(msg.get("dialog.title"))
                        .canCloseWithEscape(true)
                        .body(List.of(DialogBody.plainMessage(msg.get("dialog.body"))))
                        .inputs(List.of(birth, gender, city))
                        .build())
                .type(DialogType.confirmation(submit, cancel)));
        player.showDialog(dialog);
    }

    private static void ensureOneInitial(List<SingleOptionDialogInput.OptionEntry> entries) {
        if (entries.isEmpty() || entries.stream().anyMatch(SingleOptionDialogInput.OptionEntry::initial)) {
            return;
        }
        SingleOptionDialogInput.OptionEntry e = entries.getFirst();
        entries.set(0, SingleOptionDialogInput.OptionEntry.create(e.id(), e.display(), true));
    }

    private static String nz(String s) {
        return s == null ? "" : s.trim();
    }
}
