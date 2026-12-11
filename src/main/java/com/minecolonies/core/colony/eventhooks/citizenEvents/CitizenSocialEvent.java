package com.minecolonies.core.colony.eventhooks.citizenEvents;

import com.minecolonies.api.util.constant.Constants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * Timeline entry for a notable social or family milestone in a colony.
 */
public class CitizenSocialEvent extends AbstractCitizenEvent
{
    public static final ResourceLocation CITIZEN_SOCIAL_EVENT_ID = new ResourceLocation(Constants.MOD_ID, "citizen_social");

    private String eventLabel = "";
    private String otherCitizenName = "";

    public CitizenSocialEvent()
    {
        super();
    }

    public CitizenSocialEvent(final BlockPos eventPos, final String citizenName, final String eventLabel, final String otherCitizenName)
    {
        super(eventPos, citizenName);
        this.eventLabel = eventLabel;
        this.otherCitizenName = otherCitizenName;
    }

    @Override
    public ResourceLocation getEventTypeId()
    {
        return CITIZEN_SOCIAL_EVENT_ID;
    }

    @Override
    public String getName()
    {
        return otherCitizenName.isEmpty() ? eventLabel : eventLabel + " — " + otherCitizenName;
    }

    @Override
    public CompoundTag serializeNBT(@NotNull final HolderLookup.Provider provider)
    {
        final CompoundTag tag = super.serializeNBT(provider);
        tag.putString("SocialEventLabel", eventLabel);
        tag.putString("OtherCitizenName", otherCitizenName);
        return tag;
    }

    @Override
    public void deserializeNBT(@NotNull final HolderLookup.Provider provider, final CompoundTag tag)
    {
        super.deserializeNBT(provider, tag);
        eventLabel = tag.getString("SocialEventLabel");
        otherCitizenName = tag.getString("OtherCitizenName");
    }

    @Override
    public void serialize(final RegistryFriendlyByteBuf buf)
    {
        super.serialize(buf);
        buf.writeUtf(eventLabel);
        buf.writeUtf(otherCitizenName);
    }

    @Override
    public void deserialize(final RegistryFriendlyByteBuf buf)
    {
        super.deserialize(buf);
        eventLabel = buf.readUtf();
        otherCitizenName = buf.readUtf();
    }

    public static CitizenSocialEvent loadFromNBT(@NotNull final HolderLookup.Provider provider, @NotNull final CompoundTag tag)
    {
        final CitizenSocialEvent event = new CitizenSocialEvent();
        event.deserializeNBT(provider, tag);
        return event;
    }

    public static CitizenSocialEvent loadFromFriendlyByteBuf(@NotNull final RegistryFriendlyByteBuf buf)
    {
        final CitizenSocialEvent event = new CitizenSocialEvent();
        event.deserialize(buf);
        return event;
    }
}
