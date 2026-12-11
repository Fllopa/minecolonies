package com.minecolonies.core.commands.citizencommands;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.core.colony.managers.CitizenManager;
import com.minecolonies.core.commands.arguments.ColonyIdArgument;
import com.minecolonies.core.commands.commandTypes.IMCColonyOfficerCommand;
import com.minecolonies.core.commands.commandTypes.IMCCommand;
import com.minecolonies.api.entity.ai.statemachine.states.CitizenAIState;
import com.minecolonies.core.entity.ai.minimal.EntityAICitizenWander;
import com.minecolonies.core.entity.citizen.EntityCitizen;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

import static com.minecolonies.core.commands.CommandArgumentNames.CITIZENID_ARG;
import static com.minecolonies.core.commands.CommandArgumentNames.COLONYID_ARG;

/**
 * Starts one short, real social session between two citizens for in-game testing.
 */
public class CommandCitizenSocialTest implements IMCColonyOfficerCommand
{
    private static final String SECOND_CITIZEN_ID_ARG = "otherCitizenId";

    @Override
    public int onExecute(final CommandContext<CommandSourceStack> context)
    {
        final IColony colony = ColonyIdArgument.getColony(context, COLONYID_ARG);
        final ICitizenData firstData = colony.getCitizenManager().getCivilian(IntegerArgumentType.getInteger(context, CITIZENID_ARG));
        final ICitizenData secondData = colony.getCitizenManager().getCivilian(IntegerArgumentType.getInteger(context, SECOND_CITIZEN_ID_ARG));

        if (firstData == null || secondData == null || firstData == secondData)
        {
            context.getSource().sendFailure(Component.literal("Both citizen IDs must belong to this colony and be different."));
            return 0;
        }

        if (firstData.isChild() || secondData.isChild())
        {
            context.getSource().sendFailure(Component.literal("The social test requires two adult citizens."));
            return 0;
        }

        final Optional<EntityCitizen> firstEntity = firstData.getEntity()
          .filter(EntityCitizen.class::isInstance).map(EntityCitizen.class::cast);
        final Optional<EntityCitizen> secondEntity = secondData.getEntity()
          .filter(EntityCitizen.class::isInstance).map(EntityCitizen.class::cast);
        if (firstEntity.isEmpty() || secondEntity.isEmpty())
        {
            context.getSource().sendFailure(Component.literal("Both citizens must be loaded in the world."));
            return 0;
        }

        final EntityCitizen first = firstEntity.get();
        final EntityCitizen second = secondEntity.get();
        if (first.level() != second.level() || first.distanceToSqr(second) > 16.0D)
        {
            context.getSource().sendFailure(Component.literal("Bring both citizens within 4 blocks of each other."));
            return 0;
        }

        final boolean firstAvailable = first.getCitizenAI().getState() == CitizenAIState.IDLE
          || first.getCitizenAI().getState() == EntityAICitizenWander.WanderState.WANDER_AT_LEISURE_SITE;
        final boolean secondAvailable = second.getCitizenAI().getState() == CitizenAIState.IDLE
          || second.getCitizenAI().getState() == EntityAICitizenWander.WanderState.WANDER_AT_LEISURE_SITE;
        if (!firstAvailable || !secondAvailable)
        {
            context.getSource().sendFailure(Component.literal("Both citizens must be idle or at a leisure site."));
            return 0;
        }

        final CitizenManager manager = (CitizenManager) colony.getCitizenManager();
        if (!manager.getRelationshipManager().startDebugConversation(firstData.getId(), secondData.getId(), first.level().getGameTime()))
        {
            context.getSource().sendFailure(Component.literal("These citizens already have an active social session."));
            return 0;
        }

        context.getSource().sendSuccess(() -> Component.literal("Test conversation started. Watch for green particles; check progress with /mc citizens info."), false);
        return 1;
    }

    @NotNull
    @Override
    public String getName()
    {
        return "socialtest";
    }

    @NotNull
    @Override
    public LiteralArgumentBuilder<CommandSourceStack> build()
    {
        return IMCCommand.newLiteral(getName())
          .then(IMCCommand.newArgument(COLONYID_ARG, ColonyIdArgument.id())
            .then(IMCCommand.newArgument(CITIZENID_ARG, IntegerArgumentType.integer(1))
              .then(IMCCommand.newArgument(SECOND_CITIZEN_ID_ARG, IntegerArgumentType.integer(1))
                .executes(this::checkPreConditionAndExecute))));
    }
}
