/*
 * Copyright (c) 2025 senseiwells
 * Licensed under the MIT License. See LICENSE file in the project root for details.
 */
package net.casual.arcade.replay.viewer

import com.mojang.brigadier.Command
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.casual.arcade.commands.CommandTree
import net.casual.arcade.commands.utils.argument
import net.casual.arcade.commands.utils.fail
import net.casual.arcade.commands.utils.literal
import net.casual.arcade.commands.utils.success
import net.casual.arcade.replay.viewer.ReplayViewerUtils.getReplayViewer
import net.casual.arcade.replay.viewer.ReplayViewerUtils.requiresReplayControl
import net.casual.arcade.replay.viewer.ReplayViewerUtils.requiresReplayOwner
import net.casual.arcade.utils.DateTimeUtils.formatHHMMSS
import net.casual.arcade.utils.component.*
import net.casual.arcade.utils.player.username
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.arguments.FloatArgument
import net.minecraft.commands.arguments.IntegerArgument
import net.minecraft.commands.arguments.StringArgument
import net.minecraft.commands.arguments.TimeArgument
import net.minecraft.network.chat.CommonComponents
import net.minecraft.network.chat.Component
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

public open class ReplayViewerCommands: CommandTree<CommandSourceStack> {
    override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
        return CommandTree.buildLiteral("replay") {
            literal("view") {
                literal("close") {
                    requiresReplayOwner()
                    executes(::stopViewingReplay)
                }
                literal("leave") {
                    executes(::leaveViewingReplay)
                }
                literal("speed") {
                    requiresReplayControl()
                    argument("multiplier", FloatArgument.floatArg(0.05F)) {
                        executes(::setViewingReplaySpeed)
                    }
                }
                literal("pause") {
                    requiresReplayControl()
                    executes { pauseViewingReplay(it, true) }
                }
                literal("unpause") {
                    requiresReplayControl()
                    executes { pauseViewingReplay(it, false) }
                }
                literal("restart") {
                    requiresReplayControl()
                    executes(::restartViewingReplay)
                }
                literal("progress") {
                    literal("show") {
                        executes(::showReplayProgress)
                    }
                    literal("hide") {
                        executes(::hideReplayProgress)
                    }
                }
                literal("camera") {
                    literal("reset") {
                        executes(::resetCamera)
                    }
                }
                literal("jump") {
                    requiresReplayControl()
                    literal("to") {
                        literal("marker") {
                            literal("unnamed") {
                                argument("offset", TimeArgument.time(Int.MIN_VALUE)) {
                                    executes { jumpToMarker(it, name = null) }
                                }
                                executes { jumpToMarker(it, null, 0) }
                            }
                            literal("named") {
                                argument("name", StringArgument.string()) {
                                    argument("offset", TimeArgument.time(Int.MIN_VALUE)) {
                                        executes(::jumpToMarker)
                                    }
                                    executes { jumpToMarker(it, offset = 0) }
                                }
                            }
                        }
                        literal("timestamp") {
                            argument("timestamp", TimeArgument.unboundedTime()) {
                                executes(::jumpTo)
                            }
                        }
                    }
                }
                literal("list") {
                    literal("markers") {
                        executes(::listMarkers)
                    }
                    literal("viewers") {
                        executes(::listViewers)
                    }
                }
            }
        }
    }

    private fun stopViewingReplay(context: CommandContext<CommandSourceStack>): Int {
        context.source.getReplayViewer().session.close()
        return Command.SINGLE_SUCCESS
    }

    private fun leaveViewingReplay(context: CommandContext<CommandSourceStack>): Int {
        val viewer = context.source.getReplayViewer()
        viewer.session.leave(viewer.player)
        return Command.SINGLE_SUCCESS
    }

    private fun setViewingReplaySpeed(context: CommandContext<CommandSourceStack>): Int {
        val speed = FloatArgument.getFloat(context, "multiplier")
        val viewer = context.source.getReplayViewer()
        viewer.session.setSpeed(speed)
        return context.source.success("Successfully set replay speed to $speed")
    }

    private fun pauseViewingReplay(context: CommandContext<CommandSourceStack>, paused: Boolean): Int {
        val viewer = context.source.getReplayViewer()
        val verb = if (paused) "paused" else "unpaused"
        if (viewer.session.setPaused(paused)) {
            return context.source.success("Successfully $verb replay")
        }
        return context.source.fail("Replay was already $verb")
    }

    private fun restartViewingReplay(context: CommandContext<CommandSourceStack>): Int {
        val viewer = context.source.getReplayViewer()
        viewer.session.jumpTo(Duration.ZERO)
        return context.source.success("Successfully restarted replay")
    }

    private fun showReplayProgress(context: CommandContext<CommandSourceStack>): Int {
        val viewer = context.source.getReplayViewer()
        if (viewer.showProgress()) {
            return context.source.success("Successfully showing replay progress bar")
        }
        return context.source.fail("Progress bar was already shown")
    }

    private fun hideReplayProgress(context: CommandContext<CommandSourceStack>): Int {
        val viewer = context.source.getReplayViewer()
        if (viewer.hideProgress()) {
            return context.source.success("Successfully hidden replay progress bar")
        }
        return context.source.fail("Progress bar was already hidden")
    }

    private fun resetCamera(context: CommandContext<CommandSourceStack>): Int {
        val viewer = context.source.getReplayViewer()
        viewer.resetCameraToLastPlayerPosition()
        return context.source.success("Successfully reset camera")
    }

    private fun jumpToMarker(
        context: CommandContext<CommandSourceStack>,
        name: String? = StringArgument.getString(context, "name"),
        offset: Int = IntegerArgument.getInteger(context, "offset")
    ): Int {
        val viewer = context.source.getReplayViewer()
        if (viewer.session.jumpToMarker(name, (offset * 50).milliseconds)) {
            return context.source.success("Successfully jumped to marker")
        }
        return context.source.fail("No such marker found, or offset too large")
    }

    private fun jumpTo(context: CommandContext<CommandSourceStack>): Int {
        val viewer = context.source.getReplayViewer()
        val time = IntegerArgument.getInteger(context, "timestamp")
        if (viewer.session.jumpTo((time * 50).milliseconds)) {
            return context.source.success("Successfully jumped to timestamp")
        }
        return context.source.fail("Timestamp provided was outside of recording")
    }

    private fun listMarkers(context: CommandContext<CommandSourceStack>): Int {
        val viewer = context.source.getReplayViewer()
        val markers = viewer.session.getMarkers()
        if (markers.isEmpty()) {
            return context.source.success("Replay has no markers")
        }
        val component = markers.joinToComponent { (val name, val timestamp) ->
            Component {
                empty() + literal(timestamp.formatHHMMSS()).yellow().bold() + ": " + literal(name ?: "Unnamed").lime()
            }
        }
        return context.source.success(component)
    }

    private fun listViewers(context: CommandContext<CommandSourceStack>): Int {
        val source = context.source.getReplayViewer()
        val component = source.session.viewers().joinToComponent(CommonComponents.NEW_LINE) { viewer ->
            val component = Component.literal(viewer.player.username).lime()
            if (viewer.isOwner) {
                component.append(Component.literal(" (Owner)").yellow())
            }
            component
        }
        return context.source.success(component)
    }

    public companion object {
        public val DEFAULT: ReplayViewerCommands = ReplayViewerCommands()
    }
}