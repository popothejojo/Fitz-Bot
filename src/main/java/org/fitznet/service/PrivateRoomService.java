package org.fitznet.service;

import lombok.extern.slf4j.Slf4j;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.entities.channel.unions.AudioChannelUnion;
import net.dv8tion.jda.api.events.channel.ChannelDeleteEvent;
import net.dv8tion.jda.api.events.guild.voice.GuildVoiceUpdateEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Service;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Service responsible for creating and managing private voice channels.
 * Handles automatic cleanup of empty private rooms and permission management.
 */
@Slf4j
@Service
public class PrivateRoomService extends ListenerAdapter {

    private static final String PRIVATE_ROOM_PREFIX = "Private Room";
    private static final String PRIVATE_CATEGORY_NAME = "🔒 Private Rooms";
    private static final int MAX_PRIVATE_ROOMS_PER_USER = 3;
    private static final int CLEANUP_DELAY_MINUTES = 5;

    private final ConcurrentHashMap<Long, String> privateRooms = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Integer> userRoomCount = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);

    /**
     * Creates a private voice channel for two members.
     * The channel is invisible to other guild members and only accessible by the two specified users.
     *
     * @param guild the guild where the channel will be created
     * @param requester the member who requested the private room
     * @param invitee the member being invited to the private room
     * @return a CompletableFuture containing the created VoiceChannel
     */
    public CompletableFuture<VoiceChannel> createPrivateRoom(Guild guild, Member requester, Member invitee) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                // Check rate limiting
                long requesterId = requester.getIdLong();
                int currentRooms = userRoomCount.getOrDefault(requesterId, 0);

                if (currentRooms >= MAX_PRIVATE_ROOMS_PER_USER) {
                    throw new IllegalStateException("User has reached the maximum number of private rooms (" + MAX_PRIVATE_ROOMS_PER_USER + ")");
                }

                // Get or create private category
                Category privateCategory = getOrCreatePrivateCategory(guild);

                // Generate unique room name
                String roomName = generateRoomName(requester, invitee);

                // Create the voice channel
                VoiceChannel voiceChannel = privateCategory.createVoiceChannel(roomName)
                    .addPermissionOverride(guild.getPublicRole(),
                        null,
                        EnumSet.of(Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT))
                    .addPermissionOverride(requester,
                        EnumSet.of(Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK, Permission.VOICE_USE_VAD),
                        null)
                    .addPermissionOverride(invitee,
                        EnumSet.of(Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK, Permission.VOICE_USE_VAD),
                        null)
                    .complete();

                // Set user limit after creation
                voiceChannel.getManager().setUserLimit(2).queue();

                // Track the private room
                privateRooms.put(voiceChannel.getIdLong(), requester.getId());
                userRoomCount.merge(requesterId, 1, Integer::sum);

                // Schedule cleanup check
                scheduleEmptyRoomCleanup(voiceChannel);

                log.info("Created private room '{}' (ID: {}) for {} and {}",
                    roomName, voiceChannel.getId(),
                    requester.getEffectiveName(), invitee.getEffectiveName());

                return voiceChannel;

            } catch (Exception e) {
                log.error("Failed to create private room for {} and {}",
                    requester.getEffectiveName(), invitee.getEffectiveName(), e);
                throw new RuntimeException("Failed to create private room", e);
            }
        });
    }

    /**
     * Gets or creates the private rooms category.
     *
     * @param guild the guild to search in
     * @return the private rooms category
     */
    private Category getOrCreatePrivateCategory(Guild guild) {
        return guild.getCategoriesByName(PRIVATE_CATEGORY_NAME, true)
            .stream()
            .findFirst()
            .orElseGet(() -> {
                Category category = guild.createCategory(PRIVATE_CATEGORY_NAME)
                    .addPermissionOverride(guild.getPublicRole(),
                        null,
                        EnumSet.of(Permission.VIEW_CHANNEL))
                    .complete();

                log.info("Created private rooms category in guild: {}", guild.getName());
                return category;
            });
    }

    /**
     * Generates a unique room name for the two members.
     *
     * @param requester the member who requested the room
     * @param invitee the member being invited
     * @return a unique room name
     */
    private String generateRoomName(Member requester, Member invitee) {
        String timestamp = String.valueOf(System.currentTimeMillis() % 10000);
        return String.format("%s - %s & %s (%s)",
            PRIVATE_ROOM_PREFIX,
            requester.getEffectiveName(),
            invitee.getEffectiveName(),
            timestamp);
    }

    /**
     * Schedules a cleanup task for an empty private room.
     *
     * @param voiceChannel the voice channel to monitor
     */
    private void scheduleEmptyRoomCleanup(VoiceChannel voiceChannel) {
        scheduler.schedule(() -> {
            try {
                // Refresh channel data and check if it still exists
                VoiceChannel updatedChannel = voiceChannel.getGuild().getVoiceChannelById(voiceChannel.getId());
                if (updatedChannel != null && updatedChannel.getMembers().isEmpty()) {
                    cleanupPrivateRoom(updatedChannel, "Empty for " + CLEANUP_DELAY_MINUTES + " minutes");
                }
            } catch (Exception e) {
                log.warn("Error during scheduled cleanup of private room {}", voiceChannel.getId(), e);
            }
        }, CLEANUP_DELAY_MINUTES, TimeUnit.MINUTES);
    }

    /**
     * Cleans up a private room by deleting it and updating tracking data.
     *
     * @param voiceChannel the channel to clean up
     * @param reason the reason for cleanup
     */
    private void cleanupPrivateRoom(VoiceChannel voiceChannel, String reason) {
        try {
            long channelId = voiceChannel.getIdLong();
            String creatorId = privateRooms.get(channelId);

            if (creatorId != null) {
                // Update user room count
                long creatorIdLong = Long.parseLong(creatorId);
                userRoomCount.computeIfPresent(creatorIdLong, (k, v) -> v > 1 ? v - 1 : null);

                // Remove from tracking
                privateRooms.remove(channelId);
            }

            // Delete the channel
            voiceChannel.delete()
                .reason("Private room cleanup: " + reason)
                .queue(
                    success -> log.info("Cleaned up private room '{}' - {}", voiceChannel.getName(), reason),
                    error -> log.warn("Failed to delete private room '{}': {}", voiceChannel.getName(), error.getMessage())
                );

        } catch (Exception e) {
            log.error("Error cleaning up private room '{}'", voiceChannel.getName(), e);
        }
    }

    /**
     * Handles voice channel updates to detect when private rooms become empty.
     */
    @Override
    public void onGuildVoiceUpdate(@NotNull GuildVoiceUpdateEvent event) {
        AudioChannelUnion leftChannelUnion = event.getChannelLeft();

        // Check if someone left a voice channel and if it's a private room
        if (leftChannelUnion instanceof VoiceChannel leftChannel &&
            privateRooms.containsKey(leftChannel.getIdLong())) {

            // If the room is now empty, schedule cleanup
            if (leftChannel.getMembers().isEmpty()) {
                scheduler.schedule(() -> {
                    // Double-check the room is still empty before cleanup
                    VoiceChannel updatedChannel = leftChannel.getGuild().getVoiceChannelById(leftChannel.getId());
                    if (updatedChannel != null && updatedChannel.getMembers().isEmpty()) {
                        cleanupPrivateRoom(updatedChannel, "All members left");
                    }
                }, 30, TimeUnit.SECONDS); // Brief delay to handle quick reconnects
            }
        }
    }

    /**
     * Handles channel deletion events to clean up tracking data.
     */
    @Override
    public void onChannelDelete(@NotNull ChannelDeleteEvent event) {
        if (event.getChannel() instanceof VoiceChannel voiceChannel) {
            long channelId = voiceChannel.getIdLong();
            String creatorId = privateRooms.remove(channelId);

            if (creatorId != null) {
                long creatorIdLong = Long.parseLong(creatorId);
                userRoomCount.computeIfPresent(creatorIdLong, (k, v) -> v > 1 ? v - 1 : null);
                log.debug("Removed tracking data for deleted private room: {}", voiceChannel.getName());
            }
        }
    }

    /**
     * Shutdown the service and cleanup resources.
     */
    public void shutdown() {
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(30, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
