package net.casual.arcade.tests.manual.commands

import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.casual.arcade.commands.CommandTree
import net.casual.arcade.commands.utils.executes
import net.casual.arcade.commands.utils.literal
import net.casual.arcade.utils.MathUtils.rotationAnglesTowards
import net.casual.arcade.utils.TimeUtils.Seconds
import net.casual.arcade.utils.TimeUtils.Ticks
import net.casual.arcade.utils.coroutine.delay
import net.casual.arcade.utils.coroutine.launch
import net.casual.arcade.virtual.entity.SimpleParentVirtualEntity
import net.casual.arcade.virtual.entity.SimpleVirtualEntity
import net.casual.arcade.virtual.entity.attachment.SimpleVirtualEntityAttachment
import net.casual.arcade.virtual.entity.location.VirtualPosition
import net.casual.arcade.virtual.entity.location.VirtualRotation
import net.casual.arcade.virtual.entity.utils.attach
import net.casual.arcade.virtual.entity.utils.attachWithParentObservers
import net.casual.arcade.virtual.entity.utils.createVirtualEntityAttachment
import net.casual.arcade.virtual.entity.utils.removeVirtualEntityAttachment
import net.casual.arcade.virtual.visuals.entity.mannequin.MimickingVirtualMannequin
import net.casual.arcade.utils.shapes.impl.RegularPolygonShape
import net.minecraft.commands.CommandBuildContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.phys.Vec3

@Suppress("unused")
object VirtualEntityTestCommand: CommandTree<CommandSourceStack> {
    override fun create(buildContext: CommandBuildContext): LiteralArgumentBuilder<CommandSourceStack> {
        return CommandTree.buildLiteral("virtual-entity") {
            literal("level-attachment") {
                executes(::testLevelAttachment)
            }
            literal("parent-ve") {
                executes(::testParentEntity)
            }
            literal("mannequin") {
                executes(::testMimickingMannequin)
            }
        }
    }

    private fun testLevelAttachment(context: CommandContext<CommandSourceStack>) {
        val level = context.source.level
        val position = context.source.position
        val shape = RegularPolygonShape(position, 5.0, 10)
        val attachment = level.createVirtualEntityAttachment(::SimpleVirtualEntityAttachment)
        for (point in shape) {
            val zombie = attachment.attach { a -> SimpleVirtualEntity(EntityTypes.ZOMBIE, a) }
            zombie.position = VirtualPosition.Absolute(point)
            zombie.rotation = VirtualRotation.Absolute(point.rotationAnglesTowards(position))
        }
        context.source.server.launch {
            delay(10.Seconds)
            level.removeVirtualEntityAttachment(attachment)
        }
    }

    private fun testParentEntity(context: CommandContext<CommandSourceStack>) {
        val level = context.source.level
        val position = context.source.position
        val attachment = level.createVirtualEntityAttachment(::SimpleVirtualEntityAttachment)
        val root = attachment.attach(::SimpleParentVirtualEntity)
        root.position = VirtualPosition.Absolute(position)
        val shape = RegularPolygonShape(Vec3.ZERO, 3.0, 10)
        for (point in shape) {
            root.attachWithParentObservers { a, o ->
                val slime = SimpleVirtualEntity(EntityTypes.SLIME, a, o)
                slime.position = VirtualPosition.Relative(point)
                slime.rotation = VirtualRotation.Absolute(point.rotationAnglesTowards(Vec3.ZERO))
                slime
            }
        }
        context.source.server.launch {
            repeat(50) {
                root.position += Vec3(0.1, 0.0, 0.0)
                delay(1.Ticks)
            }
            level.removeVirtualEntityAttachment(attachment)
        }
    }

    private fun testMimickingMannequin(context: CommandContext<CommandSourceStack>) {
        val level = context.source.level
        val position = context.source.position
        val attachment = level.createVirtualEntityAttachment(::SimpleVirtualEntityAttachment)
        val mannequin = attachment.attach(::MimickingVirtualMannequin)
        mannequin.position = VirtualPosition.Absolute(position)
    }
}