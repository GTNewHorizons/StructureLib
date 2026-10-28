package com.gtnewhorizon.structurelib.command;

import java.util.List;
import java.util.Map;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.util.ChatComponentText;

import com.gtnewhorizon.structurelib.observer.ObserverStats;
import com.gtnewhorizon.structurelib.observer.StructureCoordinator;
import com.gtnewhorizon.structurelib.observer.StructureOverlord;
import com.gtnewhorizon.structurelib.observer.StructureOverlords;

/**
 * The {@code /structurelib stats} command, which reports the structure observer's counters for each observed dimension
 * and the timings of its structure checks.
 */
public class CommandStructureLib extends CommandBase {

    @Override
    public String getCommandName() {
        return "structurelib";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/structurelib stats";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args) {
        return args.length == 1 ? getListOfStringsMatchingLastWord(args, "stats") : null;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length != 1 || !args[0].equals("stats")) throw new WrongUsageException(getCommandUsage(sender));
        for (Map.Entry<Integer, StructureOverlord> e : StructureOverlords.overlords().entrySet()) {
            StructureOverlord overlord = e.getValue();
            ObserverStats stats = overlord.stats();
            send(
                    sender,
                    String.format(
                            "Dimension %d: %d records observing %d cells; %d passes, %.3f ms average, %.3f ms most; %d cells changed",
                            e.getKey(),
                            overlord.recordCount(),
                            overlord.observedCells(),
                            stats.passes(),
                            stats.averagePassMillis(),
                            stats.maxPassMillis(),
                            stats.changedCells()));
            send(
                    sender,
                    String.format(
                            "  Block audit: %d cells read, %d unreported changes, last cycle %d ticks of %d cycles, time cap reached in %.1f%% of ticks",
                            stats.auditedCells(),
                            stats.auditDifferences(),
                            stats.lastCycleTicks(),
                            stats.auditCycles(),
                            stats.auditCappedShare() * 100));
            if (stats.auditDifferences() > 0) {
                long[] ages = stats.differencesByAge();
                send(
                        sender,
                        String.format(
                                "  Unreported changes by time unread: under 1 s %d, 10 s %d, 1 min %d, 10 min %d, longer %d",
                                ages[0],
                                ages[1],
                                ages[2],
                                ages[3],
                                ages[4]));
                send(sender, "  Unreported changes by block: " + stats.differencesByBlock());
            }
        }
        StructureCoordinator coordinator = StructureOverlords.coordinatorIfStarted();
        if (coordinator != null) send(
                sender,
                String.format(
                        "Checks: %d run, %.3f ms average, %.3f ms most",
                        coordinator.checksRun(),
                        coordinator.averageCheckMillis(),
                        coordinator.maxCheckMillis()));
    }

    private static void send(ICommandSender sender, String line) {
        sender.addChatMessage(new ChatComponentText(line));
    }
}
