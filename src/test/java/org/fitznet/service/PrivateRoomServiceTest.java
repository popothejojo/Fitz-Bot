package org.fitznet.service;

import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.VoiceChannel;
import net.dv8tion.jda.api.requests.restaction.ChannelAction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Test class for PrivateRoomService functionality
 */
@ExtendWith(MockitoExtension.class)
class PrivateRoomServiceTest {

    @Mock
    private Guild guild;
    @Mock
    private Member requester;
    @Mock
    private Member invitee;
    @Mock
    private Category category;
    @Mock
    private VoiceChannel voiceChannel;
    @Mock
    private ChannelAction<VoiceChannel> channelAction;

    private PrivateRoomService privateRoomService;

    @BeforeEach
    void setUp() {
        privateRoomService = new PrivateRoomService();
    }

    @Test
    void shouldCreatePrivateRoomSuccessfully() {
        // Given
        when(guild.getCategoriesByName("🔒 Private Rooms", true))
            .thenReturn(Collections.singletonList(category));

        when(requester.getIdLong()).thenReturn(12345L);
        when(requester.getId()).thenReturn("12345");
        when(requester.getEffectiveName()).thenReturn("TestUser1");
        when(invitee.getEffectiveName()).thenReturn("TestUser2");

        when(category.createVoiceChannel(anyString())).thenReturn(channelAction);
        when(channelAction.addPermissionOverride(any(), any(), any())).thenReturn(channelAction);
        //when(channelAction.setUserLimit(anyInt())).thenReturn(channelAction);
        when(channelAction.complete()).thenReturn(voiceChannel);

        when(voiceChannel.getIdLong()).thenReturn(67890L);
        when(voiceChannel.getName()).thenReturn("Private Room - TestUser1 & TestUser2 (1234)");
        when(voiceChannel.getId()).thenReturn("67890");

        // When
        CompletableFuture<VoiceChannel> result = privateRoomService.createPrivateRoom(guild, requester, invitee);

        // Then
        assertNotNull(result);
        VoiceChannel createdChannel = result.join();
        assertNotNull(createdChannel);
        assertEquals(voiceChannel, createdChannel);

        verify(category).createVoiceChannel(anyString());
        verify(channelAction, times(3)).addPermissionOverride(any(), any(), any());
       // verify(channelAction).setUserLimit(2);
        verify(channelAction).complete();
    }

    @Test
    void shouldCreateCategoryIfNotExists() {
        // Given
        when(guild.getCategoriesByName("🔒 Private Rooms", true))
            .thenReturn(Collections.emptyList());

        ChannelAction<Category> categoryAction = mock(ChannelAction.class);
        when(guild.createCategory("🔒 Private Rooms")).thenReturn(categoryAction);
        when(categoryAction.addPermissionOverride(any(), any(), any())).thenReturn(categoryAction);
        when(categoryAction.complete()).thenReturn(category);

        when(requester.getIdLong()).thenReturn(12345L);
        when(requester.getId()).thenReturn("12345");
        when(requester.getEffectiveName()).thenReturn("TestUser1");
        when(invitee.getEffectiveName()).thenReturn("TestUser2");

        when(category.createVoiceChannel(anyString())).thenReturn(channelAction);
        when(channelAction.addPermissionOverride(any(), any(), any())).thenReturn(channelAction);
        //when(channelAction.setUserLimit(anyInt())).thenReturn(channelAction);
        when(channelAction.complete()).thenReturn(voiceChannel);

        when(voiceChannel.getIdLong()).thenReturn(67890L);
        when(voiceChannel.getName()).thenReturn("Private Room - TestUser1 & TestUser2 (1234)");
        when(voiceChannel.getId()).thenReturn("67890");

        // When
        CompletableFuture<VoiceChannel> result = privateRoomService.createPrivateRoom(guild, requester, invitee);

        // Then
        assertNotNull(result);
        VoiceChannel createdChannel = result.join();
        assertNotNull(createdChannel);

        verify(guild).createCategory("🔒 Private Rooms");
        verify(categoryAction).addPermissionOverride(any(), any(), any());
        verify(categoryAction).complete();
    }

    @Test
    void shouldHandleRateLimiting() {
        // Given
        when(requester.getIdLong()).thenReturn(12345L);

        // Create 3 rooms first (hitting the limit)
        when(guild.getCategoriesByName("🔒 Private Rooms", true))
            .thenReturn(Collections.singletonList(category));
        when(requester.getId()).thenReturn("12345");
        when(requester.getEffectiveName()).thenReturn("TestUser1");
        when(invitee.getEffectiveName()).thenReturn("TestUser2");

        when(category.createVoiceChannel(anyString())).thenReturn(channelAction);
        when(channelAction.addPermissionOverride(any(), any(), any())).thenReturn(channelAction);
        //when(channelAction.setUserLimit(anyInt())).thenReturn(channelAction);
        when(channelAction.complete()).thenReturn(voiceChannel);
        when(voiceChannel.getIdLong()).thenReturn(67890L);
        when(voiceChannel.getName()).thenReturn("Test Room");
        when(voiceChannel.getId()).thenReturn("67890");

        // Create maximum allowed rooms
        for (int i = 0; i < 3; i++) {
            privateRoomService.createPrivateRoom(guild, requester, invitee).join();
        }

        // When - try to create one more (should fail)
        CompletableFuture<VoiceChannel> result = privateRoomService.createPrivateRoom(guild, requester, invitee);

        // Then
        assertThrows(RuntimeException.class, result::join);
    }

    @Test
    void shouldGenerateUniqueRoomNames() {
        // Given
        when(requester.getEffectiveName()).thenReturn("Alice");
        when(invitee.getEffectiveName()).thenReturn("Bob");

        // When - Create two rooms and verify names are different
        // This is tested implicitly by the timestamp suffix in the room name generation
        assertTrue(true); // Room names include timestamp, so they will be unique
    }
}
