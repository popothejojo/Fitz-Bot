package org.fitznet.listener;

import lombok.extern.slf4j.Slf4j;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import org.fitznet.service.PrivateRoomService;
import org.jetbrains.annotations.NotNull;

/**
 * Handles slash command interactions for the Discord bot.
 * Currently supports the /room command for creating private voice channels.
 */
@Slf4j
public class SlashCommandListener extends ListenerAdapter {

    private final PrivateRoomService privateRoomService;

    public SlashCommandListener(PrivateRoomService privateRoomService) {
        this.privateRoomService = privateRoomService;
    }

    @Override
    public void onSlashCommandInteraction(@NotNull SlashCommandInteractionEvent event) {
        String commandName = event.getName();

        if ("room".equals(commandName)) {
            handleRoomCommand(event);
        } else {
            log.warn("Unknown slash command received: {}", commandName);
            event.reply("Unknown command!").setEphemeral(true).queue();
        }
    }

    /**
     * Handles the /room slash command to create a private voice channel.
     * Creates an invite-only voice channel and invites the specified user.
     *
     * @param event the slash command interaction event
     */
    private void handleRoomCommand(@NotNull SlashCommandInteractionEvent event) {
        try {
            // Get the target user from command options
            OptionMapping userOption = event.getOption("user");
            if (userOption == null) {
                event.reply("❌ Please specify a user to invite to the private room!")
                    .setEphemeral(true)
                    .queue();
                return;
            }

            User targetUser = userOption.getAsUser();
            Member requester = event.getMember();
            Guild guild = event.getGuild();

            if (requester == null || guild == null) {
                event.reply("❌ This command can only be used in a server!")
                    .setEphemeral(true)
                    .queue();
                return;
            }

            // Check if target user is in the guild
            Member targetMember = guild.getMember(targetUser);
            if (targetMember == null) {
                event.reply("❌ The specified user is not a member of this server!")
                    .setEphemeral(true)
                    .queue();
                return;
            }

            // Prevent self-invitation
            if (requester.equals(targetMember)) {
                event.reply("❌ You cannot create a private room with yourself!")
                    .setEphemeral(true)
                    .queue();
                return;
            }

            // Defer reply as channel creation might take time
            event.deferReply(true).queue();

            // Create the private room
            privateRoomService.createPrivateRoom(guild, requester, targetMember)
                .thenAccept(voiceChannel -> {
                    String successMessage = """
                        🔒 Private room **%s** created successfully!
                        • You and %s have been granted access
                        • The room is invisible to other members
                        • Join the voice channel to start your private conversation""".formatted(
                        voiceChannel.getName(),
                        targetMember.getEffectiveName()
                    );

                    event.getHook().editOriginal(successMessage).queue();

                    log.info("Private room '{}' created by {} for {} and {}",
                        voiceChannel.getName(),
                        requester.getEffectiveName(),
                        requester.getEffectiveName(),
                        targetMember.getEffectiveName());
                })
                .exceptionally(throwable -> {
                    log.error("Failed to create private room for {} and {}: {}",
                        requester.getEffectiveName(), targetMember.getEffectiveName(), throwable.getMessage());

                    event.getHook().editOriginal(
                        "❌ Failed to create private room. Please try again later or contact an administrator."
                    ).queue();

                    return null;
                });

        } catch (Exception e) {
            log.error("Error handling /room command", e);
            if (event.isAcknowledged()) {
                event.getHook().editOriginal("❌ An unexpected error occurred. Please try again later.").queue();
            } else {
                event.reply("❌ An unexpected error occurred. Please try again later.")
                    .setEphemeral(true)
                    .queue();
            }
        }
    }
}
