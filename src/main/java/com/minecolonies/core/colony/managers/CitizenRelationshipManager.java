package com.minecolonies.core.colony.managers;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.core.colony.CitizenData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Stores sparse, colony-wide social relationships. A pair is stored once,
 * using the two citizen IDs in a canonical order.
 */
public final class CitizenRelationshipManager
{
    private static final String TAG_RELATIONSHIPS = "SocialRelationships";
    private static final String TAG_FIRST = "First";
    private static final String TAG_SECOND = "Second";
    private static final String TAG_FAMILIARITY = "Familiarity";
    private static final String TAG_FRIENDSHIP = "Friendship";
    private static final String TAG_ROMANCE = "Romance";
    private static final String TAG_INTERACTIONS = "Interactions";
    private static final String TAG_ENCOUNTERS = "Encounters";
    private static final String TAG_LAST_INTERACTION = "LastInteraction";
    private static final String TAG_LAST_ENCOUNTER = "LastEncounter";
    private static final String TAG_LAST_CONVERSATION = "LastConversation";
    private static final String TAG_DATING = "Dating";
    private static final String TAG_DATES_COMPLETED = "DatesCompleted";
    private static final String TAG_LAST_DATE = "LastDate";
    private static final String TAG_FAMILY_ACTIVITIES = "FamilyActivities";

    private static final long ENCOUNTER_COOLDOWN_TICKS = 1200L;

    private final Map<Long, Relationship> relationships = new HashMap<>();
    private final Map<Long, Conversation> conversations = new HashMap<>();
    private final Map<Long, Conversation> dates = new HashMap<>();
    private final Map<Long, Conversation> familyActivities = new HashMap<>();
    private long lastCommunityGatheringEvent;
    private final Runnable dirtyCallback;

    public CitizenRelationshipManager(final Runnable dirtyCallback)
    {
        this.dirtyCallback = dirtyCallback;
    }

    /**
     * Records that two citizens have repeatedly encountered one another.
     * An encounter establishes familiarity only; it is not treated as a
     * conversation or shared activity and therefore cannot create friendship.
     */
    public void recordEncounter(@NotNull final ICitizenData first, @NotNull final ICitizenData second, final long worldTime)
    {
        if (first.getId() == second.getId() || first.getColony() != second.getColony())
        {
            return;
        }

        final Relationship relationship = getOrCreate(first.getId(), second.getId());
        if (relationship.encounters > 0 && worldTime - relationship.lastEncounter < ENCOUNTER_COOLDOWN_TICKS)
        {
            return;
        }
        relationship.familiarity = increase(relationship.familiarity, 1);
        relationship.encounters++;
        relationship.lastEncounter = worldTime;
        relationship.lastInteraction = worldTime;
        dirtyCallback.run();
    }

    /**
     * Records a real conversation after the social interaction system has
     * confirmed that both citizens participated.
     */
    public void recordConversation(@NotNull final ICitizenData first, @NotNull final ICitizenData second, final long worldTime)
    {
        if (first.getId() == second.getId() || first.getColony() != second.getColony())
        {
            return;
        }

        final Relationship relationship = getOrCreate(first.getId(), second.getId());
        relationship.familiarity = increase(relationship.familiarity, 2);
        final int compatibility = getPersonalityCompatibility(first, second);
        // Repeated contact must establish familiarity before friendship grows.
        final int friendshipGain = relationship.familiarity >= 3 ? (compatibility >= 70 ? 2 : 1) : 0;
        relationship.friendship = increase(relationship.friendship, friendshipGain);
        relationship.interactions++;
        relationship.lastInteraction = worldTime;
        relationship.lastConversation = worldTime;

        // Romantic development is gated behind repeated real conversations,
        // established friendship, adult age and reciprocal compatibility.
        if (!first.isChild() && !second.isChild() && !first.isRelatedTo(second)
              && first.getPartner() == null && second.getPartner() == null
              && relationship.interactions >= 6 && relationship.friendship >= 10
              && compatibility >= 70
              && hasReciprocalRomanticTraits(first, second))
        {
            relationship.romance = increase(relationship.romance, 1);
        }
        dirtyCallback.run();
    }

    private boolean hasReciprocalRomanticTraits(final ICitizenData first, final ICitizenData second)
    {
        if (!(first instanceof CitizenData firstData) || !(second instanceof CitizenData secondData))
        {
            return false;
        }
        return firstData.getPersonality().getSociability() >= 35
          && firstData.getPersonality().getEmpathy() >= 35
          && secondData.getPersonality().getSociability() >= 35
          && secondData.getPersonality().getEmpathy() >= 35;
    }

    /**
     * Starts a short, reciprocal conversation session between two citizens.
     * Both citizens must be available in leisure AI before this is called.
     */
    public boolean startConversation(final int firstId, final int secondId, final long worldTime, final long durationTicks)
    {
        if (firstId <= 0 || secondId <= 0 || firstId == secondId)
        {
            return false;
        }

        final long pairKey = key(firstId, secondId);
        if (conversations.containsKey(pairKey) || dates.containsKey(pairKey) || familyActivities.containsKey(pairKey))
        {
            return false;
        }

        final Relationship relationship = relationships.get(pairKey);
        if (relationship != null && relationship.interactions > 0 && worldTime - relationship.lastConversation < 2400L)
        {
            return false;
        }

        conversations.put(pairKey, new Conversation(worldTime + Math.max(1L, durationTicks)));
        return true;
    }

    /**
     * Starts a short conversation for an explicit in-game diagnostic command.
     * This bypasses only the normal conversation cooldown; the command validates
     * that both adult citizens are present together at a leisure site.
     */
    public boolean startDebugConversation(final int firstId, final int secondId, final long worldTime)
    {
        if (firstId <= 0 || secondId <= 0 || firstId == secondId)
        {
            return false;
        }

        final long pairKey = key(firstId, secondId);
        if (conversations.containsKey(pairKey) || dates.containsKey(pairKey) || familyActivities.containsKey(pairKey))
        {
            return false;
        }

        conversations.put(pairKey, new Conversation(worldTime + 100L));
        return true;
    }

    public boolean hasConversation(final int firstId, final int secondId)
    {
        return conversations.containsKey(key(firstId, secondId));
    }

    /** Allows at most one colony-wide gathering entry every 24,000 ticks. */
    public boolean tryMarkCommunityGathering(final long worldTime)
    {
        if (lastCommunityGatheringEvent > 0L && worldTime - lastCommunityGatheringEvent < 24000L)
        {
            return false;
        }
        lastCommunityGatheringEvent = worldTime;
        dirtyCallback.run();
        return true;
    }

    /** Starts a short shared family activity for related citizens or partners. */
    public boolean startFamilyActivity(final ICitizenData first, final ICitizenData second, final long worldTime, final long durationTicks)
    {
        if (first.getId() == second.getId() || first.getColony() != second.getColony()
              || !(first.isRelatedTo(second) || first.getPartner() == second || second.getPartner() == first))
        {
            return false;
        }
        final long pairKey = key(first.getId(), second.getId());
        final Relationship relationship = getOrCreate(first.getId(), second.getId());
        if (familyActivities.containsKey(pairKey) || conversations.containsKey(pairKey) || dates.containsKey(pairKey)
              || (relationship.familyActivities > 0 && worldTime - relationship.lastFamilyActivity < 1200L))
        {
            return false;
        }
        familyActivities.put(pairKey, new Conversation(worldTime + Math.max(1L, durationTicks)));
        return true;
    }

    public boolean hasFamilyActivity(final int firstId, final int secondId)
    {
        return familyActivities.containsKey(key(firstId, secondId));
    }

    public boolean completeFamilyActivity(final ICitizenData first, final ICitizenData second, final long worldTime)
    {
        final long pairKey = key(first.getId(), second.getId());
        final Conversation activity = familyActivities.get(pairKey);
        final Relationship relationship = relationships.get(pairKey);
        if (activity == null || relationship == null || worldTime < activity.endTime)
        {
            return false;
        }
        familyActivities.remove(pairKey);
        relationship.familyActivities++;
        relationship.lastFamilyActivity = worldTime;
        relationship.familiarity = increase(relationship.familiarity, 1);
        dirtyCallback.run();
        return true;
    }

    public void cancelFamilyActivity(final int firstId, final int secondId)
    {
        familyActivities.remove(key(firstId, secondId));
    }

    public int getFamilyActivityCount(final int firstId, final int secondId)
    {
        final Relationship relationship = relationships.get(key(firstId, secondId));
        return relationship == null ? 0 : relationship.familyActivities;
    }

    /** Starts a date only after both adults have developed mutual romantic interest. */
    public boolean startDate(final int firstId, final int secondId, final long worldTime, final long durationTicks)
    {
        if (firstId <= 0 || secondId <= 0 || firstId == secondId)
        {
            return false;
        }
        final long pairKey = key(firstId, secondId);
        final Relationship relationship = relationships.get(pairKey);
        if (relationship == null || relationship.romance <= 0 || relationship.dating
              || dates.containsKey(pairKey) || conversations.containsKey(pairKey) || familyActivities.containsKey(pairKey)
              || (relationship.datesCompleted > 0 && worldTime - relationship.lastDate < 2400L))
        {
            return false;
        }
        dates.put(pairKey, new Conversation(worldTime + Math.max(1L, durationTicks)));
        return true;
    }

    public boolean hasDate(final int firstId, final int secondId)
    {
        return dates.containsKey(key(firstId, secondId));
    }

    /** A date is counted once, after both participants remain together for its duration. */
    public boolean completeDate(final ICitizenData first, final ICitizenData second, final long worldTime)
    {
        final long pairKey = key(first.getId(), second.getId());
        final Conversation date = dates.get(pairKey);
        final Relationship relationship = relationships.get(pairKey);
        if (date == null || relationship == null || worldTime < date.endTime)
        {
            return false;
        }
        dates.remove(pairKey);
        relationship.datesCompleted++;
        relationship.lastDate = worldTime;
        relationship.romance = increase(relationship.romance, 1);
        if (relationship.datesCompleted >= 2)
        {
            relationship.dating = true;
        }
        dirtyCallback.run();
        return true;
    }

    public void cancelDate(final int firstId, final int secondId)
    {
        dates.remove(key(firstId, secondId));
    }

    /** Removes abandoned sessions after a participant unloads or leaves the area. */
    public void expireSessions(final long worldTime)
    {
        conversations.entrySet().removeIf(entry -> worldTime > entry.getValue().endTime + 1200L);
        dates.entrySet().removeIf(entry -> worldTime > entry.getValue().endTime + 1200L);
        familyActivities.entrySet().removeIf(entry -> worldTime > entry.getValue().endTime + 1200L);
    }

    /**
     * Completes the shared session once. The second citizen to tick cannot
     * award duplicate relationship progress.
     */
    public boolean completeConversation(final ICitizenData first, final ICitizenData second, final long worldTime)
    {
        final long pairKey = key(first.getId(), second.getId());
        final Conversation conversation = conversations.get(pairKey);
        if (conversation == null || worldTime < conversation.endTime)
        {
            return false;
        }

        conversations.remove(pairKey);
        recordConversation(first, second, worldTime);
        return true;
    }

    public void cancelConversation(final int firstId, final int secondId)
    {
        conversations.remove(key(firstId, secondId));
    }

    /**
     * Symmetric personality similarity from 0 to 100. Similarity affects
     * friendship growth, while conversation itself always builds familiarity.
     */
    public int getPersonalityCompatibility(final ICitizenData first, final ICitizenData second)
    {
        if (!(first instanceof CitizenData firstData) || !(second instanceof CitizenData secondData))
        {
            return 50;
        }

        final var firstPersonality = firstData.getPersonality();
        final var secondPersonality = secondData.getPersonality();
        final int totalDifference =
          Math.abs(firstPersonality.getSociability() - secondPersonality.getSociability())
          + Math.abs(firstPersonality.getEmpathy() - secondPersonality.getEmpathy())
          + Math.abs(firstPersonality.getCuriosity() - secondPersonality.getCuriosity())
          + Math.abs(firstPersonality.getAmbition() - secondPersonality.getAmbition())
          + Math.abs(firstPersonality.getPlayfulness() - secondPersonality.getPlayfulness());
        return 100 - totalDifference / 5;
    }

    public int getFamiliarity(final int firstId, final int secondId)
    {
        final Relationship relationship = relationships.get(key(firstId, secondId));
        return relationship == null ? 0 : relationship.familiarity;
    }

    public int getFriendship(final int firstId, final int secondId)
    {
        final Relationship relationship = relationships.get(key(firstId, secondId));
        return relationship == null ? 0 : relationship.friendship;
    }

    public int getRomanticAffinity(final int firstId, final int secondId)
    {
        final Relationship relationship = relationships.get(key(firstId, secondId));
        return relationship == null ? 0 : relationship.romance;
    }

    public boolean hasMutualRomanticInterest(final int firstId, final int secondId)
    {
        final Relationship relationship = relationships.get(key(firstId, secondId));
        return relationship != null && relationship.romance > 0;
    }

    public boolean areDating(final int firstId, final int secondId)
    {
        final Relationship relationship = relationships.get(key(firstId, secondId));
        return relationship != null && relationship.dating;
    }

    public int getInteractionCount(final int firstId, final int secondId)
    {
        final Relationship relationship = relationships.get(key(firstId, secondId));
        return relationship == null ? 0 : relationship.interactions;
    }

    public int getEncounterCount(final int firstId, final int secondId)
    {
        final Relationship relationship = relationships.get(key(firstId, secondId));
        return relationship == null ? 0 : relationship.encounters;
    }

    public void removeCitizen(final int citizenId)
    {
        relationships.entrySet().removeIf(entry ->
                firstId(entry.getKey()) == citizenId || secondId(entry.getKey()) == citizenId);
        conversations.keySet().removeIf(pair -> firstId(pair) == citizenId || secondId(pair) == citizenId);
        dates.keySet().removeIf(pair -> firstId(pair) == citizenId || secondId(pair) == citizenId);
        familyActivities.keySet().removeIf(pair -> firstId(pair) == citizenId || secondId(pair) == citizenId);
    }

    /** Removes saved relationships that reference citizens absent from the loaded colony. */
    public void retainCitizens(final Set<Integer> validCitizenIds)
    {
        relationships.entrySet().removeIf(entry ->
                !validCitizenIds.contains(firstId(entry.getKey())) || !validCitizenIds.contains(secondId(entry.getKey())));
    }

    public void read(@NotNull final CompoundTag tag)
    {
        relationships.clear();
        lastCommunityGatheringEvent = Math.max(0L, tag.getLong("LastCommunityGatheringEvent"));
        conversations.clear();
        dates.clear();
        familyActivities.clear();
        final ListTag list = tag.getList(TAG_RELATIONSHIPS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++)
        {
            final CompoundTag entry = list.getCompound(i);
            final int first = entry.getInt(TAG_FIRST);
            final int second = entry.getInt(TAG_SECOND);
            if (first == second || first <= 0 || second <= 0)
            {
                continue;
            }

            final Relationship relationship = new Relationship();
            relationship.familiarity = clamp(entry.getInt(TAG_FAMILIARITY));
            relationship.friendship = clamp(entry.getInt(TAG_FRIENDSHIP));
            relationship.romance = clamp(entry.getInt(TAG_ROMANCE));
            relationship.interactions = Math.max(0, entry.getInt(TAG_INTERACTIONS));
            relationship.encounters = Math.max(0, entry.getInt(TAG_ENCOUNTERS));
            relationship.lastInteraction = Math.max(0L, entry.getLong(TAG_LAST_INTERACTION));
            relationship.lastEncounter = Math.max(0L, entry.getLong(TAG_LAST_ENCOUNTER));
            relationship.lastConversation = Math.max(0L, entry.getLong(TAG_LAST_CONVERSATION));
            relationship.dating = entry.getBoolean(TAG_DATING);
            relationship.datesCompleted = Math.max(0, entry.getInt(TAG_DATES_COMPLETED));
            relationship.lastDate = Math.max(0L, entry.getLong(TAG_LAST_DATE));
            relationship.familyActivities = Math.max(0, entry.getInt(TAG_FAMILY_ACTIVITIES));
            relationship.lastFamilyActivity = Math.max(0L, entry.getLong("LastFamilyActivity"));
            relationships.put(key(first, second), relationship);
        }
    }

    public void write(@NotNull final CompoundTag tag)
    {
        tag.putLong("LastCommunityGatheringEvent", lastCommunityGatheringEvent);
        final ListTag list = new ListTag();
        for (final Map.Entry<Long, Relationship> entry : relationships.entrySet())
        {
            final CompoundTag value = new CompoundTag();
            value.putInt(TAG_FIRST, firstId(entry.getKey()));
            value.putInt(TAG_SECOND, secondId(entry.getKey()));
            value.putInt(TAG_FAMILIARITY, entry.getValue().familiarity);
            value.putInt(TAG_FRIENDSHIP, entry.getValue().friendship);
            value.putInt(TAG_ROMANCE, entry.getValue().romance);
            value.putInt(TAG_INTERACTIONS, entry.getValue().interactions);
            value.putInt(TAG_ENCOUNTERS, entry.getValue().encounters);
            value.putLong(TAG_LAST_INTERACTION, entry.getValue().lastInteraction);
            value.putLong(TAG_LAST_ENCOUNTER, entry.getValue().lastEncounter);
            value.putLong(TAG_LAST_CONVERSATION, entry.getValue().lastConversation);
            value.putBoolean(TAG_DATING, entry.getValue().dating);
            value.putInt(TAG_DATES_COMPLETED, entry.getValue().datesCompleted);
            value.putLong(TAG_LAST_DATE, entry.getValue().lastDate);
            value.putInt(TAG_FAMILY_ACTIVITIES, entry.getValue().familyActivities);
            value.putLong("LastFamilyActivity", entry.getValue().lastFamilyActivity);
            list.add(value);
        }
        tag.put(TAG_RELATIONSHIPS, list);
    }

    private Relationship getOrCreate(final int first, final int second)
    {
        return relationships.computeIfAbsent(key(first, second), ignored -> new Relationship());
    }

    private static int increase(final int value, final int amount)
    {
        return Math.min(100, value + amount);
    }

    private static int clamp(final int value)
    {
        return Math.max(0, Math.min(100, value));
    }

    private static long key(final int first, final int second)
    {
        final int low = Math.min(first, second);
        final int high = Math.max(first, second);
        return ((long) low << 32) | (high & 0xffffffffL);
    }

    private static int firstId(final long key)
    {
        return (int) (key >> 32);
    }

    private static int secondId(final long key)
    {
        return (int) key;
    }

    private static final class Conversation
    {
        private final long endTime;

        private Conversation(final long endTime)
        {
            this.endTime = endTime;
        }
    }

    private static final class Relationship
    {
        private int familiarity;
        private int friendship;
        private int romance;
        private int interactions;
        private int encounters;
        private long lastInteraction;
        private long lastEncounter;
        private long lastConversation;
        private boolean dating;
        private int datesCompleted;
        private long lastDate;
        private int familyActivities;
        private long lastFamilyActivity;
    }
}
