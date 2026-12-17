package ru.privatenull.integration.discord;

import github.scarsz.discordsrv.DiscordSRV;
import github.scarsz.discordsrv.api.ListenerPriority;
import github.scarsz.discordsrv.api.Subscribe;
import github.scarsz.discordsrv.api.events.DiscordReadyEvent;
import github.scarsz.discordsrv.api.events.GameChatMessagePreProcessEvent;
import github.scarsz.discordsrv.hooks.chat.ChatHook;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.plugin.Plugin;
import ru.privatenull.chat.ChatUtils;
import ru.privatenull.integration.Log;
import ru.privatenull.integration.Tasks;
import ru.privatenull.pnChatPlugin;

import java.util.Locale;

/**
 * Интеграция с DiscordSRV.
 * <ul>
 *     <li>Игра → Discord: сообщения передаются через {@link DiscordSRV#processChatMessage} после модерации pnChat,
 *     в канал DiscordSRV, указанный в {@code discordsrv.channels}.</li>
 *     <li>Собственная обработка чата DiscordSRV для событий, которые pnChat перехватывает, блокируется —
 *     иначе при {@code RespectChatPlugins: false} сообщение ушло бы дважды и в обход модерации.</li>
 *     <li>Discord → игра: pnChat регистрируется в DiscordSRV как чат-плагин, поэтому сообщения из Discord-канала
 *     админ-чата видят только администраторы, а остальные — все игроки.</li>
 * </ul>
 * Класс загружается только при наличии DiscordSRV.
 */
public final class DiscordSrvBridge implements DiscordBridge {

    private final pnChatPlugin plugin;
    private final PnChatHook chatHook = new PnChatHook();
    private final Object apiListener = new ApiListener();
    private volatile boolean hookRegistered;

    DiscordSrvBridge(pnChatPlugin plugin) {
        this.plugin = plugin;
        DiscordSRV.api.subscribe(apiListener);
        if (DiscordSRV.isReady) {
            registerChatHook();
        }
    }

    @Override
    public void forward(Player sender, String pnChannel, String message) {
        String target = discordChannelFor(pnChannel);
        if (target == null) {
            return;
        }
        String plain = ChatUtils.stripColorCodes(message).trim();
        if (plain.isEmpty()) {
            return;
        }
        Tasks.async(() -> {
            try {
                DiscordSRV.getPlugin().processChatMessage(sender, plain, target, false, null);
            } catch (Throwable failure) {
                Log.error("DiscordSRV не принял сообщение из канала " + pnChannel, failure);
            }
        });
    }

    @Override
    public void close() {
        try {
            DiscordSRV.api.unsubscribe(apiListener);
        } catch (Throwable ignored) {
        }
        if (hookRegistered) {
            try {
                DiscordSRV.getPlugin().getPluginHooks().remove(chatHook);
            } catch (Throwable ignored) {
            }
            hookRegistered = false;
        }
    }

    private synchronized void registerChatHook() {
        if (hookRegistered || !plugin.getConfig().getBoolean("discordsrv.discord-to-game")) {
            return;
        }
        DiscordSRV.getPlugin().getPluginHooks().add(chatHook);
        hookRegistered = true;
    }

    /** Имя канала DiscordSRV (ключ из его Channels) для канала pnChat; null — не отправлять. */
    private String discordChannelFor(String pnChannel) {
        String value = plugin.getConfig().getString("discordsrv.channels." + pnChannel.toLowerCase(Locale.ROOT));
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String pnChannelFor(String discordChannel) {
        if (discordChannel == null) {
            return "global";
        }
        for (String pnChannel : new String[]{"admin", "global", "local"}) {
            String mapped = discordChannelFor(pnChannel);
            if (mapped != null && mapped.equalsIgnoreCase(discordChannel)) {
                return pnChannel;
            }
        }
        return "global";
    }

    public final class ApiListener {

        @Subscribe
        public void onReady(DiscordReadyEvent event) {
            registerChatHook();
        }

        @Subscribe(priority = ListenerPriority.LOWEST)
        public void onPreProcess(GameChatMessagePreProcessEvent event) {
            // Свои сообщения pnChat передаёт без события; всё, что пришло из обычного слушателя чата
            // DiscordSRV, — это сырой текст до модерации pnChat, его отправлять нельзя.
            Event trigger = event.getTriggeringBukkitEvent();
            if (trigger != null && isChatEvent(trigger)) {
                event.setCancelled(true);
            }
        }

        private boolean isChatEvent(Event trigger) {
            return trigger instanceof AsyncPlayerChatEvent
                    || trigger.getClass().getName().equals("io.papermc.paper.event.player.AsyncChatEvent");
        }
    }

    private final class PnChatHook implements ChatHook {

        @Override
        public Plugin getPlugin() {
            return plugin;
        }

        @Override
        public boolean isEnabled() {
            return plugin.isEnabled();
        }

        // Строковая версия используется намеренно: DiscordSRV перемещает Adventure в свой пакет,
        // а метод с Component по умолчанию вызывает именно этот.
        @Override
        @SuppressWarnings("deprecation")
        public void broadcastMessageToChannel(String discordChannel, String message) {
            String text = message.replace("%channelcolor%", "");
            String pnChannel = pnChannelFor(discordChannel);
            Tasks.sync(() -> {
                if ("admin".equals(pnChannel)) {
                    String permission = plugin.getConfig().getString("admin-chat-permission", "pnchat.admin");
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        if (player.hasPermission(permission)) {
                            player.sendMessage(text);
                        }
                    }
                } else {
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        player.sendMessage(text);
                    }
                }
            });
        }
    }
}
