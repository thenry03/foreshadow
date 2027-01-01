package foreshadow;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Supplier;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import foreshadow.module.NoticeSink;

/**
 * Warnings for the player: written to the log at once, shown in chat once, in the next client tick that shows the
 * world. Not at once: a warning may come from the middle of a render pass, where new glyphs cannot be drawn. Safe to
 * call from any thread.
 */
public final class ChatNotices implements NoticeSink {
	public static final ChatNotices INSTANCE = new ChatNotices();

	private static final Logger LOGGER = LoggerFactory.getLogger(Foreshadow.MOD_ID);
	private static final String CHAT_PREFIX = "[" + Foreshadow.NAME + "] ";

	private final Queue<Supplier<String>> pending = new ConcurrentLinkedQueue<>();

	private ChatNotices() {
	}

	@Override
	public void warn(String message) {
		LOGGER.warn(Foreshadow.LOG_PREFIX + message);
		pending.add(() -> message);
	}

	/** Good news, shown in the same way. */
	public void tell(String message) {
		LOGGER.info(Foreshadow.LOG_PREFIX + message);
		pending.add(() -> message);
	}

	/**
	 * Good news that may change until the player sees the world.
	 *
	 * @param message asked when the message is about to be shown; null means there is nothing to say any more.
	 */
	public void tellWhenShown(Supplier<String> message) {
		pending.add(() -> {
			String text = message.get();
			if (text != null) {
				LOGGER.info(Foreshadow.LOG_PREFIX + text);
			}
			return text;
		});
	}

	/**
	 * Shows the queued messages in chat, each once. Every client tick; waits until the player sees the world, because
	 * chat lines fade behind a loading screen.
	 */
	public void flush() {
		Minecraft minecraft = Minecraft.getInstance();
		if (pending.isEmpty() || minecraft.player == null || minecraft.gui.screen() != null) {
			return;
		}
		Supplier<String> next;
		while ((next = pending.poll()) != null) {
			String message = next.get();
			if (message != null) {
				minecraft.gui.hud.getChat().addClientSystemMessage(
						Component.literal(CHAT_PREFIX + message).withStyle(ChatFormatting.YELLOW));
			}
		}
	}
}
