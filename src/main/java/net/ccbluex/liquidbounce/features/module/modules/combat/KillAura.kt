/*
 * LiquidBounce Hacked Client
 * A free open source mixin-based injection hacked client for Minecraft using Minecraft Forge.
 * https://github.com/CCBlueX/LiquidBounce/
 *
 * KillAura - Full port from Avocado B2 to LiquidBounce B100
 */
package net.ccbluex.liquidbounce.features.module.modules.combat

import net.ccbluex.liquidbounce.LiquidBounce
import net.ccbluex.liquidbounce.event.*
import net.ccbluex.liquidbounce.features.module.Category
import net.ccbluex.liquidbounce.features.module.Module
import net.ccbluex.liquidbounce.features.module.modules.combat.Backtrack.runWithSimulatedPosition
import net.ccbluex.liquidbounce.features.module.modules.player.Blink
import net.ccbluex.liquidbounce.features.module.modules.world.Fucker
import net.ccbluex.liquidbounce.features.module.modules.world.Nuker
import net.ccbluex.liquidbounce.features.module.modules.world.scaffolds.*
import net.ccbluex.liquidbounce.utils.attack.CPSCounter
import net.ccbluex.liquidbounce.utils.attack.CooldownHelper.getAttackCooldownProgress
import net.ccbluex.liquidbounce.utils.attack.CooldownHelper.resetLastAttackedTicks
import net.ccbluex.liquidbounce.utils.attack.EntityUtils.isLookingOnEntities
import net.ccbluex.liquidbounce.utils.attack.EntityUtils.isSelected
import net.ccbluex.liquidbounce.utils.client.BlinkUtils
import net.ccbluex.liquidbounce.utils.client.ClientUtils.runTimeTicks
import net.ccbluex.liquidbounce.utils.client.PacketUtils.sendPacket
import net.ccbluex.liquidbounce.utils.client.PacketUtils.sendPackets
import net.ccbluex.liquidbounce.utils.extensions.*
import net.ccbluex.liquidbounce.utils.inventory.InventoryUtils.serverOpenInventory
import net.ccbluex.liquidbounce.utils.inventory.ItemUtils.isConsumingItem
import net.ccbluex.liquidbounce.utils.inventory.SilentHotbar
import net.ccbluex.liquidbounce.utils.kotlin.RandomUtils.nextInt
import net.ccbluex.liquidbounce.utils.render.ColorSettingsInteger
import net.ccbluex.liquidbounce.utils.render.ColorUtils.withAlpha
import net.ccbluex.liquidbounce.utils.render.RenderUtils
import net.ccbluex.liquidbounce.utils.render.RenderUtils.drawCircle
import net.ccbluex.liquidbounce.utils.render.RenderUtils.drawEntityBox
import net.ccbluex.liquidbounce.utils.render.RenderUtils.drawPlatform
import net.ccbluex.liquidbounce.utils.rotation.RandomizationSettings
import net.ccbluex.liquidbounce.utils.rotation.RaycastUtils.raycastEntity
import net.ccbluex.liquidbounce.utils.rotation.RaycastUtils.runWithModifiedRaycastResult
import net.ccbluex.liquidbounce.utils.rotation.Rotation
import net.ccbluex.liquidbounce.utils.rotation.RotationSettings
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils.currentRotation
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils.getVectorForRotation
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils.isRotationFaced
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils.isVisible
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils.rotationDifference
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils.searchCenter
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils.serverRotation
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils.setTargetRotation
import net.ccbluex.liquidbounce.utils.rotation.RotationUtils.toRotation
import net.ccbluex.liquidbounce.utils.simulation.SimulatedPlayer
import net.ccbluex.liquidbounce.utils.timing.MSTimer
import net.ccbluex.liquidbounce.utils.timing.TickedActions.nextTick
import net.ccbluex.liquidbounce.utils.timing.TimeUtils.randomClickDelay
import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.client.gui.inventory.GuiContainer
import net.minecraft.client.settings.KeyBinding
import net.minecraft.enchantment.EnchantmentHelper
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.item.EntityArmorStand
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.item.ItemAxe
import net.minecraft.item.ItemSword
import net.minecraft.network.Packet
import net.minecraft.network.play.client.C02PacketUseEntity
import net.minecraft.network.play.client.C02PacketUseEntity.Action.*
import net.minecraft.network.play.client.C03PacketPlayer
import net.minecraft.network.play.client.C07PacketPlayerDigging
import net.minecraft.network.play.client.C07PacketPlayerDigging.Action.RELEASE_USE_ITEM
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement
import net.minecraft.network.play.client.C09PacketHeldItemChange
import net.minecraft.network.play.client.C0APacketAnimation
import net.minecraft.potion.Potion
import net.minecraft.util.*
import org.lwjgl.input.Keyboard
import java.awt.Color
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.*

object KillAura : Module("KillAura", Category.COMBAT, Keyboard.KEY_R) {

    // ===================== SETTINGS =====================

    private val simulateCooldown by boolean("SimulateCooldown", false)
    private val simulateDoubleClicking by boolean("SimulateDoubleClicking", false) { !simulateCooldown }

    private val cps by intRange("CPS", 5..8, 1..50) { !simulateCooldown }.onChanged {
        attackDelay = randomClickDelay(it.first, it.last)
    }
    private val fov by float("FOV", 180f, 0f..180f)
    private val hurtTime by int("HurtTime", 10, 0..10) { !simulateCooldown }

    private val activationSlot by boolean("ActivationSlot", false)
    private val preferredSlot by int("PreferredSlot", 1, 1..9) { activationSlot }

    private val clickOnly by boolean("ClickOnly", false)
    private val range: Float by float("Range", 3.7f, 1f..8f).onChanged {
        blockRange = blockRange.coerceAtMost(it)
    }
    private val scanRange by float("ScanRange", 2f, 0f..10f)
    private val throughWallsRange by float("ThroughWallsRange", 3f, 0f..8f)
    private val rangeSprintReduction by float("RangeSprintReduction", 0f, 0f..0.4f)
    private val rotationRandomization by float("RotationRandomization", 0f, 0f..1f) { options.rotationsActive }
    private val prioritizeClosestPoint by boolean("PrioritizeClosestPoint", false) { options.rotationsActive }

    private val options = RotationSettings(this).withoutKeepRotation()

    // RotationMode: None, Basic, Smooth, Legit, Bezier, NCP, Snap
    private val rotationMode by choices(
        "RotationMode", arrayOf("None", "Basic", "Smooth", "Legit", "Bezier", "NCP", "Snap"), "Smooth"
    )
    private val bezierFactor by float("BezierFactor", 1f, 0.1f..1.0f) { rotationMode == "Bezier" }

    private val priority by choices(
        "Priority", arrayOf(
            "Health", "Distance", "Direction", "LivingTime",
            "Armor", "HurtResistance", "HurtTime", "HealthAbsorption",
            "RegenAmplifier", "OnLadder", "InLiquid", "InWeb"
        ), "Distance"
    )
    private val targetMode by choices("TargetMode", arrayOf("Single", "Switch", "Multi"), "Single")
    private val limitedMultiTargets by int("LimitedMultiTargets", 0, 0..50) { targetMode == "Multi" }
    private val maxSwitchFOV by float("MaxSwitchFOV", 90f, 30f..180f) { targetMode == "Switch" }
    private val switchDelay by int("SwitchDelay", 15, 1..1000) { targetMode == "Switch" }

    // AutoBlock - đầy đủ modes từ Avocado B2
    val autoBlock by choices(
        "AutoBlock", arrayOf(
            "Off", "Packet", "Fake",
            "Vanilla", "VanillaReBlock", "ImperfectVanilla",
            "NCP", "NewNCP",
            "Grim",
            "Intave", "OldIntave",
            "Universal",
            "Watchdog", "Watchdog2", "Watchdog117",
            "Legit"
        ), "Legit"
    )
    private val blockMaxRange by float("BlockMaxRange", 3f, 0f..8f) { autoBlock == "Packet" }
    private val unblockMode by choices("UnblockMode", arrayOf("Stop", "Switch", "Empty"), "Stop") {
        autoBlock == "Packet"
    }
    private val releaseAutoBlock by boolean("ReleaseAutoBlock", true) {
        autoBlock !in arrayOf("Off", "Fake")
    }
    val forceBlockRender by boolean("ForceBlockRender", true) {
        autoBlock !in arrayOf("Off", "Fake") && releaseAutoBlock
    }
    private val ignoreTickRule by boolean("IgnoreTickRule", false) {
        autoBlock !in arrayOf("Off", "Fake") && releaseAutoBlock
    }
    private val blockRate by int("BlockRate", 100, 1..100) {
        autoBlock !in arrayOf("Off", "Fake") && releaseAutoBlock
    }
    private val uncpAutoBlock by boolean("UpdatedNCPAutoBlock", false) {
        autoBlock !in arrayOf("Off", "Fake") && !releaseAutoBlock
    }
    private val switchStartBlock by boolean("SwitchStartBlock", false) {
        autoBlock !in arrayOf("Off", "Fake")
    }
    private val interactAutoBlock by boolean("InteractAutoBlock", true) {
        autoBlock !in arrayOf("Off", "Fake")
    }
    val blinkAutoBlock by boolean("BlinkAutoBlock", false) { autoBlock !in arrayOf("Off", "Fake") }
    private val blinkBlockTicks by int("BlinkBlockTicks", 3, 2..5) {
        autoBlock !in arrayOf("Off", "Fake") && blinkAutoBlock
    }

    private val smartAutoBlock by boolean("SmartAutoBlock", false) { autoBlock == "Packet" }
    private val forceBlock by boolean("ForceBlockWhenStill", true) { smartAutoBlock }
    private val checkWeapon by boolean("CheckEnemyWeapon", true) { smartAutoBlock }
    private var blockRange: Float by float("BlockRange", range, 1f..8f) { smartAutoBlock }
        .onChange { _, new -> new.coerceAtMost(range) }
    private val maxOwnHurtTime by int("MaxOwnHurtTime", 3, 0..10) { smartAutoBlock }
    private val maxDirectionDiff by float("MaxOpponentDirectionDiff", 60f, 30f..180f) { smartAutoBlock }
    private val maxSwingProgress by int("MaxOpponentSwingProgress", 1, 0..5) { smartAutoBlock }

    private val swing by boolean("Swing", true)
    private val keepSprint by boolean("KeepSprint", true)
    private val rawPacketAttack by boolean("RawPacketAttack", false) { keepSprint }

    private val autoF5 by boolean("AutoF5", false)
    private val onScaffold by boolean("OnScaffold", false)
    private val onDestroyBlock by boolean("OnDestroyBlock", false)

    private val raycastValue = boolean("RayCast", true) { options.rotationsActive }
    private val raycast by raycastValue
    private val raycastIgnored by boolean("RayCastIgnored", false) {
        raycastValue.isActive() && options.rotationsActive
    }
    private val livingRaycast by boolean("LivingRayCast", true) {
        raycastValue.isActive() && options.rotationsActive
    }

    private val useHitDelay by boolean("UseHitDelay", false)
    private val hitDelayTicks by int("HitDelayTicks", 1, 1..5) { useHitDelay }

    private val generateClicksBasedOnDist by boolean("GenerateClicksBasedOnDistance", false)
    private val cpsMultiplier by intRange("CPS-Multiplier", 1..2, 1..10) { generateClicksBasedOnDist }
    private val distanceFactor by floatRange("DistanceFactor", 5F..10F, 1F..10F) { generateClicksBasedOnDist }

    private val generateSpotBasedOnDistance by boolean("GenerateSpotBasedOnDistance", false) { options.rotationsActive }
    private val randomization = RandomizationSettings(this) { options.rotationsActive }
    private val outBorder by boolean("OutBorder", false) { options.rotationsActive }

    private val highestBodyPointToTargetValue = choices(
        "HighestBodyPointToTarget", arrayOf("Head", "Body", "Feet"), "Head"
    ) { options.rotationsActive }.onChange { _, new ->
        val newPoint = RotationUtils.BodyPoint.fromString(new)
        val lowestPoint = RotationUtils.BodyPoint.fromString(lowestBodyPointToTarget)
        RotationUtils.coerceBodyPoint(newPoint, lowestPoint, RotationUtils.BodyPoint.HEAD).displayName
    }
    private val highestBodyPointToTarget: String by highestBodyPointToTargetValue

    private val lowestBodyPointToTargetValue = choices(
        "LowestBodyPointToTarget", arrayOf("Head", "Body", "Feet"), "Feet"
    ) { options.rotationsActive }.onChange { _, new ->
        val newPoint = RotationUtils.BodyPoint.fromString(new)
        val highestPoint = RotationUtils.BodyPoint.fromString(highestBodyPointToTarget)
        RotationUtils.coerceBodyPoint(newPoint, RotationUtils.BodyPoint.FEET, highestPoint).displayName
    }
    private val lowestBodyPointToTarget: String by lowestBodyPointToTargetValue

    private val horizontalBodySearchRange by floatRange("HorizontalBodySearchRange", 0f..1f, 0f..1f) {
        options.rotationsActive
    }
    private val predictClientMovement by int("PredictClientMovement", 2, 0..5)
    private val predictOnlyWhenOutOfRange by boolean("PredictOnlyWhenOutOfRange", false) {
        predictClientMovement != 0
    }
    private val predictEnemyPosition by float("PredictEnemyPosition", 1.5f, -1f..2f)
    private val forceFirstHit by boolean("ForceFirstHit", false) { !respectMissCooldown && !useHitDelay }

    private val failSwing by boolean("FailSwing", true) { swing && options.rotationsActive }
    private val respectMissCooldown by boolean("RespectMissCooldown", false) {
        swing && failSwing && options.rotationsActive
    }
    private val swingOnlyInAir by boolean("SwingOnlyInAir", true) { swing && failSwing && options.rotationsActive }
    private val maxRotationDifferenceToSwing by float("MaxRotationDifferenceToSwing", 180f, 0f..180f) {
        swing && failSwing && options.rotationsActive
    }
    private val swingWhenTicksLate = boolean("SwingWhenTicksLate", false) {
        swing && failSwing && maxRotationDifferenceToSwing != 180f && options.rotationsActive
    }
    private val ticksLateToSwing by int("TicksLateToSwing", 4, 0..20) {
        swing && failSwing && swingWhenTicksLate.isActive() && options.rotationsActive
    }
    private val renderBoxOnSwingFail by boolean("RenderBoxOnSwingFail", false) { failSwing }
    private val renderBoxColor = ColorSettingsInteger(this, "RenderBoxColor") { renderBoxOnSwingFail }.with(Color.CYAN)
    private val renderBoxFadeSeconds by float("RenderBoxFadeSeconds", 1f, 0f..5f) { renderBoxOnSwingFail }

    private val simulateClosingInventory by boolean("SimulateClosingInventory", false) { !noInventoryAttack }
    private val noInventoryAttack by boolean("NoInvAttack", false)
    private val noInventoryDelay by int("NoInvDelay", 200, 0..500) { noInventoryAttack }
    private val noConsumeAttack by choices("NoConsumeAttack", arrayOf("Off", "NoHits", "NoRotation"), "Off").subjective()

    private val mark by choices("Mark", arrayOf("None", "Platform", "Box", "Circle"), "None").subjective()
    private val fakeSharp by boolean("FakeSharp", true).subjective()
    private val renderAimPointBox by boolean("RenderAimPointBox", false).subjective()
    private val aimPointBoxColor by color("AimPointBoxColor", Color.CYAN) { renderAimPointBox }.subjective()
    private val aimPointBoxSize by float("AimPointBoxSize", 0.1f, 0f..0.2F) { renderAimPointBox }.subjective()
    private val circleStartColor by color("CircleStartColor", Color.BLUE) { mark == "Circle" }.subjective()
    private val circleEndColor by color("CircleEndColor", Color.CYAN.withAlpha(0)) { mark == "Circle" }.subjective()
    private val fillInnerCircle by boolean("FillInnerCircle", false) { mark == "Circle" }.subjective()
    private val withHeight by boolean("WithHeight", true) { mark == "Circle" }.subjective()
    private val animateHeight by boolean("AnimateHeight", false) { withHeight }.subjective()
    private val heightRange by floatRange("HeightRange", 0.0f..0.4f, -2f..2f) { withHeight }.subjective()
    private val extraWidth by float("ExtraWidth", 0F, 0F..2F) { mark == "Circle" }.subjective()
    private val animateCircleY by boolean("AnimateCircleY", true) { fillInnerCircle || withHeight }.subjective()
    private val circleYRange by floatRange("CircleYRange", 0F..0.5F, 0F..2F) { animateCircleY }.subjective()
    private val duration by float("Duration", 1.5F, 0.5F..3F, suffix = "Seconds") {
        animateCircleY || animateHeight
    }.subjective()
    private val boxOutline by boolean("Outline", true) { mark == "Box" }.subjective()

    // ===================== MODULE STATE =====================

    var target: EntityLivingBase? = null
    private var hittable = false
    private val prevTargetEntities = mutableListOf<Int>()
    private val pastTargets = ArrayDeque<Int>()

    private val attackTimer = MSTimer()
    private var attackDelay = 0
    private var clicks = 0
    private var attackTickTimes = mutableListOf<Pair<MovingObjectPosition, Int>>()
    private var containerOpen = -1L

    var renderBlocking = false
    var blockStatus = false
    private var blockStopInDead = false
    private var blockTicks = 0
    var hitTicks = 0

    private val switchTimer = MSTimer()
    private var blinked = false
    private val swingFails = mutableListOf<SwingFailData>()
    private val packetQueue = ConcurrentLinkedQueue<Packet<*>>()
    private var swingPacketSent = false
    private var cachedCanBlock = false

    // ===================== CACHED CAN BLOCK =====================

    private fun updateCanBlock() {
        val player = mc.thePlayer
        val tgt = target
        if (player == null || tgt == null || player.heldItem?.item !is ItemSword) {
            cachedCanBlock = false; return
        }
        if (autoBlock == "Packet") {
            cachedCanBlock = player.getDistanceToEntityBox(tgt) <= blockMaxRange
            return
        }
        if (smartAutoBlock) {
            if (player.isMoving && forceBlock) { cachedCanBlock = false; return }
            if (checkWeapon && tgt.heldItem?.item !is ItemSword &&
                tgt.heldItem?.item !is ItemAxe) { cachedCanBlock = false; return }
            if (player.hurtTime > maxOwnHurtTime) { cachedCanBlock = false; return }
            val rtp = toRotation(player.hitBox.center, true, tgt)
            if (rotationDifference(rtp, tgt.rotation) > maxDirectionDiff) { cachedCanBlock = false; return }
            if (tgt.swingProgressInt > maxSwingProgress) { cachedCanBlock = false; return }
            if (tgt.getDistanceToEntityBox(player) > blockRange) { cachedCanBlock = false; return }
        }
        cachedCanBlock = true
    }

    // ===================== TOGGLE =====================

    override fun onToggle(state: Boolean) {
        target = null
        hittable = false
        prevTargetEntities.clear()
        pastTargets.clear()
        attackTickTimes.clear()
        attackTimer.reset()
        clicks = 0
        blockTicks = 0
        hitTicks = 0
        swingPacketSent = false

        val pending = packetQueue.toList()
        packetQueue.clear()
        pending.forEach { mc.netHandler?.networkManager?.sendPacket(it) }

        if (blinkAutoBlock) { BlinkUtils.unblink(); blinked = false }
        if (autoF5) mc.gameSettings.thirdPersonView = 0

        stopBlocking(true)
        swingFails.clear()
    }

    // ===================== EVENTS =====================

    val onMotion = handler<MotionEvent> { event ->
        if (event.eventState == EventState.PRE) {
            packetQueue.forEach { mc.netHandler?.networkManager?.sendPacket(it) }
            packetQueue.clear()

            hitTicks++

            val heldItem = mc.thePlayer?.heldItem
            if (heldItem == null || heldItem.item !is ItemSword) {
                if (blockStatus) { blockStatus = false; renderBlocking = false }
            }

            if (target != null && canBlock) handlePreBlock()
            else handleCantPreBlock()

        } else if (event.eventState == EventState.POST) {
            if (target != null && canBlock) handlePostMotionBlock()
        }
    }

    val onRotationUpdate = handler<RotationUpdateEvent> {
        update()
    }

    fun update() {
        if (cancelRun || (noInventoryAttack && (mc.currentScreen is GuiContainer ||
                    System.currentTimeMillis() - containerOpen < noInventoryDelay))) return
        updateTarget()
        if (autoF5 && mc.gameSettings.thirdPersonView != 1 && target != null)
            mc.gameSettings.thirdPersonView = 1
    }

    val onWorld = handler<WorldEvent> {
        attackTickTimes.clear()
        pastTargets.clear()
        if (blinkAutoBlock && BlinkUtils.isBlinking) BlinkUtils.unblink()
        swingFails.clear()
    }

    val onTick = handler<GameTickEvent>(priority = 2) {
        val player = mc.thePlayer ?: return@handler
        updateCanBlock()

        if (attackTimer.hasTimePassed(attackDelay)) {
            if (cps.last > 0) clicks++
            attackTimer.reset()
            attackDelay = randomClickDelay(cps.first, cps.last)
        }

        if (blockStatus && player.heldItem?.item !is ItemSword) {
            blockStatus = false; renderBlocking = false; return@handler
        }
        if (shouldPrioritize()) { target = null; renderBlocking = false; return@handler }
        if (clickOnly && !mc.gameSettings.keyBindAttack.isKeyDown) { clicks = 0; return@handler }
        if (cancelRun) { target = null; hittable = false; stopBlocking(); return@handler }
        if (autoBlock == "Packet" && blockStatus && releaseAutoBlock && !ignoreTickRule && target != null) {
            sendPacket(C07PacketPlayerDigging(RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN))
            blockStatus = false
            renderBlocking = false
        }
        if (noInventoryAttack && (mc.currentScreen is GuiContainer ||
                    System.currentTimeMillis() - containerOpen < noInventoryDelay)) {
            target = null; hittable = false
            if (mc.currentScreen is GuiContainer) containerOpen = System.currentTimeMillis()
            return@handler
        }
        if (simulateCooldown && getAttackCooldownProgress() < 1f) return@handler

        if (target == null && !blockStopInDead) { blockStopInDead = true; stopBlocking(); return@handler }

        if (blinkAutoBlock) handleBlinkAutoBlock(player)

        if (target != null) {
            if (autoBlock == "Packet" && player.getDistanceToEntityBox(target!!) > blockMaxRange && blockStatus) {
                stopBlocking(true); return@handler
            } else if (autoBlock != "Off" && !releaseAutoBlock) {
                renderBlocking = true
            }

            val extraClicks = if (simulateDoubleClicking && !simulateCooldown) nextInt(-1, 1) else 0
            val generatedClicks = if (generateClicksBasedOnDist) {
                val d = player.getDistanceToEntityBox(target!!)
                ((d / distanceFactor.random()) * cpsMultiplier.random()).roundToInt()
            } else 0

            var maxClicks = clicks + extraClicks + generatedClicks
            val prevHittable = hittable
            updateHittable()
            if (!prevHittable && hittable && maxClicks == 0 && forceFirstHit) maxClicks++

            repeat(maxClicks) {
                val wasBlocking = blockStatus
                runAttack(it == 0, it + 1 == maxClicks)
                clicks--
                if (wasBlocking && !blockStatus && (releaseAutoBlock && !ignoreTickRule || autoBlock == "Off"))
                    return@handler
            }
        } else {
            renderBlocking = false
        }
    }

    val onRender3D = handler<Render3DEvent> {
        handleFailedSwings()
        drawAimPointBox()

        if (cancelRun) { target = null; hittable = false; return@handler }
        if (noInventoryAttack && (mc.currentScreen is GuiContainer ||
                    System.currentTimeMillis() - containerOpen < noInventoryDelay)) {
            target = null; hittable = false
            if (mc.currentScreen is GuiContainer) containerOpen = System.currentTimeMillis()
            return@handler
        }

        target ?: return@handler

        val hittableColor = if (hittable) Color(37, 126, 255, 70) else Color(255, 0, 0, 70)

        if (targetMode != "Multi") {
            when (mark.lowercase()) {
                "none" -> return@handler
                "platform" -> drawPlatform(target!!, hittableColor)
                "box" -> drawEntityBox(target!!, hittableColor, boxOutline)
                "circle" -> drawCircle(
                    target!!, duration * 1000F,
                    heightRange.takeIf { animateHeight } ?: heightRange.endInclusive..heightRange.endInclusive,
                    extraWidth, fillInnerCircle, withHeight,
                    circleYRange.takeIf { animateCircleY },
                    circleStartColor.rgb, circleEndColor.rgb
                )
            }
        }
    }

    // ===================== AUTOBLOCK HANDLERS =====================

    private fun handlePreBlock() {
        val player = mc.thePlayer ?: return

        when (autoBlock) {
            "Legit" -> {
                val dist = player.getDistanceToEntityBox(target!!)
                if (dist < 3f && hitTicks <= 5) {
                    KeyBinding.onTick(mc.gameSettings.keyBindUseItem.keyCode)
                } else {
                    mc.gameSettings.keyBindUseItem.pressTime = 0
                }
                blockTicks++
            }

            "Grim", "Watchdog117" -> {
                val slot = getCurrentHotbarSlot()
                queuePacket(C09PacketHeldItemChange((slot % 8) + 1))
                queuePacket(C09PacketHeldItemChange(slot))
                blockRaw(false, false)
            }

            "NewNCP" -> {
                if (blockStatus) {
                    val slot = getCurrentHotbarSlot()
                    queuePacket(C09PacketHeldItemChange((slot % 8) + 1))
                    queuePacket(C09PacketHeldItemChange(slot))
                    blockStatus = false
                }
            }

            "OldIntave" -> {
                if (player.isUsingItem) {
                    val slot = getCurrentHotbarSlot()
                    queuePacket(C09PacketHeldItemChange((slot % 8) + 1))
                    queuePacket(C09PacketHeldItemChange(slot))
                }
            }

            "Universal" -> {
                if (mc.playerController.curBlockDamageMP != 0f &&
                    mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                ) { blockTicks = 0; return }

                blockTicks++
                if (blockTicks > 5) blockTicks = 2

                when (blockTicks) {
                    2 -> blockRaw(false, true)
                    3 -> unblockRaw(false)
                }
            }

            "Watchdog" -> {
                if (mc.playerController.curBlockDamageMP != 0f &&
                    mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                ) blockTicks = 0

                blockTicks++
                if (blockTicks >= 3) blockTicks = 1

                when (blockTicks) {
                    1 -> { blockRaw(false, true); BlinkUtils.unblink() }
                }
            }

            "Watchdog2" -> {
                if (mc.playerController.curBlockDamageMP != 0f &&
                    mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                ) { blockTicks = 0; return }

                blockTicks++
                if (blockTicks >= 3) blockTicks = 1

                when (blockTicks) {
                    1 -> { blockRaw(false, true); BlinkUtils.unblink() }
                    2 -> {
                        val slotId = ThreadLocalRandom.current().nextInt(7) + 2
                        if (player.ticksExisted % 3 == 0) {
                            val slot = getCurrentHotbarSlot()
                            sendPacket(C09PacketHeldItemChange(slotId))
                            sendPacket(C09PacketHeldItemChange(slot))
                        }
                    }
                }
            }
        }
    }

    private fun handleCantPreBlock() {
        when (autoBlock) {
            "Universal", "Watchdog", "Watchdog2" -> blockTicks = 0
            "Legit" -> blockTicks = 0
        }
    }

    private fun handlePostAttackBlock() {
        when (autoBlock) {
            "Intave" -> blockRaw(false, false)
            "Vanilla" -> { if (hitTicks != 0) blockRaw(false, true) }
            "ImperfectVanilla" -> {
                if (hitTicks == 1 && mc.thePlayer.isSwingInProgress && Math.random() > 0.1)
                    blockRaw(false, true)
            }
            "VanillaReBlock" -> { if (hitTicks == 1) blockRaw(false, true) }
        }
    }

    private fun handlePostMotionBlock() {
        when (autoBlock) {
            "Packet" -> { }
            "NCP", "NewNCP" -> blockRaw(true, false)
            "Universal" -> { if (blockTicks == 3) BlinkUtils.unblink() }
        }
    }

    private fun handleBlinkAutoBlock(player: EntityPlayerSP) {
        when (player.ticksExisted % (blinkBlockTicks + 1)) {
            0 -> { if (blockStatus && !blinked && !BlinkUtils.isBlinking) blinked = true }
            1 -> { if (blockStatus && blinked && BlinkUtils.isBlinking) stopBlocking() }
            blinkBlockTicks -> {
                if (!blockStatus && blinked && BlinkUtils.isBlinking) {
                    BlinkUtils.unblink(); blinked = false
                    target?.let { startBlocking(it, interactAutoBlock, autoBlock == "Fake") }
                }
            }
        }
    }

    // ===================== ATTACK =====================

    private fun runAttack(isFirstClick: Boolean, isLastClick: Boolean) {
        val currentTarget = this.target ?: return
        val player = mc.thePlayer ?: return
        val world = mc.theWorld ?: return

        if (noConsumeAttack == "NoHits" && isConsumingItem()) return

        val multi = targetMode == "Multi"
        val manipulateInventory = simulateClosingInventory && !noInventoryAttack && serverOpenInventory

        if (autoBlock == "Legit" && !player.isBlocking && hitTicks < 2) return
        if (hittable && currentTarget.hurtTime > hurtTime) return

        if (!hittable && options.rotationsActive) {
            if (swing && failSwing) {
                val rotation = currentRotation ?: player.rotation
                if (rotationDifference(rotation) > maxRotationDifferenceToSwing) {
                    if (!(swingWhenTicksLate.isActive() && ticksSinceClick() >= ticksLateToSwing)) return
                }

                runWithModifiedRaycastResult(rotation, range.toDouble(), throughWallsRange.toDouble()) {
                    if (swingOnlyInAir && !it.typeOfHit.isMiss) return@runWithModifiedRaycastResult
                    if (respectMissCooldown && ticksSinceClick() <= 1 && it.typeOfHit.isMiss)
                        return@runWithModifiedRaycastResult

                    val enterBBP = !shouldDelayClick(it.typeOfHit) ||
                            attackTickTimes.lastOrNull()?.first?.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                    if (enterBBP && isFirstClick && manipulateInventory) serverOpenInventory = false

                    val prevCooldown = mc.leftClickCounter
                    val isClientGui = mc.currentScreen?.javaClass?.`package`?.name
                        ?.contains(LiquidBounce.CLIENT_NAME, ignoreCase = true) == true
                    if (isClientGui) mc.leftClickCounter = 0

                    if (!shouldDelayClick(it.typeOfHit)) {
                        attackTickTimes += it to runTimeTicks
                        if (it.typeOfHit.isEntity) {
                            val entity = it.entityHit
                            if (entity is EntityLivingBase && isSelected(entity, true)) {
                                attackEntity(entity, isLastClick)
                            } else attackTickTimes -= it to runTimeTicks
                        } else {
                            mc.clickMouse()
                            if (renderBoxOnSwingFail) {
                                val d = (currentTarget.hitBox.center - player.eyes).lengthVector()
                                swingFails += SwingFailData(
                                    player.eyes + getVectorForRotation(rotation) * d,
                                    System.currentTimeMillis()
                                )
                            }
                        }
                    }

                    if (enterBBP && isLastClick) {
                        mc.sendClickBlockToController(true)
                        nextTick {
                            mc.sendClickBlockToController(false)
                            clicks = 0
                            if (manipulateInventory) serverOpenInventory = true
                        }
                    }
                    if (isClientGui) mc.leftClickCounter = prevCooldown
                }
            }
            return
        }

        if (manipulateInventory && isFirstClick) serverOpenInventory = false
        blockStopInDead = false

        if (!multi) {
            if (blockStatus) stopBlocking()
            attackEntity(currentTarget, isLastClick)
        } else {
            var targets = 0
            val multiRotation = currentRotation ?: player.rotation
            for (entity in world.loadedEntityList) {
                val distance = player.getDistanceToEntityBox(entity)
                if (entity is EntityLivingBase && isSelected(entity, true) && distance <= getRange(entity)) {
                    if (options.rotationsActive) {
                        val inRange = isRotationFaced(entity, range.toDouble(), multiRotation)
                        val throughWall = distance <= throughWallsRange
                        if (!inRange && !throughWall) continue
                    }
                    attackEntity(entity, isLastClick)
                    targets++
                    if (limitedMultiTargets != 0 && limitedMultiTargets <= targets) break
                }
            }
        }

        if (!isLastClick) return

        val switchMode = targetMode == "Switch"
        if (!switchMode || switchTimer.hasTimePassed(switchDelay)) {
            prevTargetEntities += currentTarget.entityId
            if (switchMode) {
                while (pastTargets.size >= 9) pastTargets.removeFirst()
                pastTargets.addLast(currentTarget.entityId)
                switchTimer.reset()
            }
        }
        if (manipulateInventory) serverOpenInventory = true
    }

    private fun attackEntity(entity: EntityLivingBase, isLastClick: Boolean) {
        val thePlayer = mc.thePlayer ?: return
        if (shouldPrioritize()) return

        if (autoBlock == "Packet") {
            if (blockStatus) {
                sendPacket(C07PacketPlayerDigging(RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN))
                blockStatus = false
                renderBlocking = false
            }
        } else if (thePlayer.isBlocking && (autoBlock == "Off" && blockStatus ||
                    releaseAutoBlock)) {
            stopBlocking()
            if (!ignoreTickRule || autoBlock == "Off") return
        }

        if (shouldDelayClick(MovingObjectPosition.MovingObjectType.ENTITY)) return

        if (!blinkAutoBlock || !BlinkUtils.isBlinking) {
            if (keepSprint && rawPacketAttack) {
                mc.playerController?.syncCurrentPlayItem()
                sendPacket(C02PacketUseEntity(entity, C02PacketUseEntity.Action.ATTACK))
                if (swing) thePlayer.swingItem()
                if (thePlayer.fallDistance > 0 && !thePlayer.onGround &&
                    !thePlayer.isOnLadder() && !thePlayer.isInWater() &&
                    !thePlayer.isPotionActive(Potion.blindness) && thePlayer.ridingEntity == null
                ) thePlayer.onCriticalHit(entity)
            } else {
                val affectSprint = false.takeIf { KeepSprint.handleEvents() || keepSprint }
                thePlayer.attackEntityWithModifiedSprint(entity, affectSprint) {
                    if (swing) thePlayer.swingItem()
                }
            }

            if (EnchantmentHelper.getModifierForCreature(thePlayer.heldItem, entity.creatureAttribute) <= 0F && fakeSharp)
                thePlayer.onEnchantmentCritical(entity)
        }

        if (canBlock) handlePostAttackBlock()
        hitTicks = 0

        if (autoBlock == "Packet") {
            if (canBlock) {
                sendPacket(C08PacketPlayerBlockPlacement(thePlayer.heldItem))
                blockStatus = true
                renderBlocking = true
            }
        } else if (autoBlock != "Off" && (thePlayer.isBlocking || canBlock) &&
            (!blinkAutoBlock && isLastClick || blinkAutoBlock && (!blinked || !BlinkUtils.isBlinking))
        ) startBlocking(entity, interactAutoBlock, autoBlock == "Fake")

        resetLastAttackedTicks()
    }

    // ===================== TARGET =====================

    private fun updateTarget(retried: Boolean = false) {
        if (shouldPrioritize()) return
        target = null

        val switchMode = targetMode == "Switch"
        val theWorld = mc.theWorld ?: return
        val thePlayer = mc.thePlayer ?: return

        var bestTarget: EntityLivingBase? = null
        var bestValue: Double? = null

        for (entity in theWorld.loadedEntityList) {
            if (entity !is EntityLivingBase || !isSelected(entity, true)) continue
            if (switchMode && entity.entityId in pastTargets) continue

            val distance = Backtrack.runWithNearestTrackedDistance(entity) {
                thePlayer.getDistanceToEntityBox(entity)
            }
            if (switchMode && distance > range && pastTargets.isNotEmpty()) continue

            val entityFov = rotationDifference(entity)
            if (distance > maxRange || (fov != 180F && entityFov > fov)) continue
            if (switchMode && !isLookingOnEntities(entity, maxSwitchFOV.toDouble())) continue

            val currentValue = when (priority.lowercase()) {
                "distance" -> distance
                "direction" -> entityFov.toDouble()
                "health" -> entity.health.toDouble()
                "livingtime" -> -entity.ticksExisted.toDouble()
                "armor" -> entity.totalArmorValue.toDouble()
                "hurtresistance" -> entity.hurtResistantTime.toDouble()
                "hurttime" -> entity.hurtTime.toDouble()
                "healthabsorption" -> (entity.health + entity.absorptionAmount).toDouble()
                "regenamplifier" -> if (entity.isPotionActive(Potion.regeneration))
                    entity.getActivePotionEffect(Potion.regeneration).amplifier.toDouble() else -1.0
                "inweb" -> if (entity.isInWeb) -1.0 else Double.MAX_VALUE
                "onladder" -> if (entity.isOnLadder) -1.0 else Double.MAX_VALUE
                "inliquid" -> if (entity.isInWater || entity.isInLava) -1.0 else Double.MAX_VALUE
                else -> null
            } ?: continue

            if (bestValue == null || currentValue < bestValue) {
                bestValue = currentValue
                bestTarget = entity
            }
        }

        if (bestTarget != null) {
            if (Backtrack.runWithNearestTrackedDistance(bestTarget) { updateRotations(bestTarget) }) {
                target = bestTarget; return
            }
        }

        if (!retried && (prevTargetEntities.isNotEmpty() || pastTargets.isNotEmpty())) {
            prevTargetEntities.clear()
            pastTargets.clear()
            updateTarget(retried = true)
        }
    }

    // ===================== ROTATIONS =====================

    private fun updateRotations(entity: Entity): Boolean {
        val player = mc.thePlayer ?: return false
        if (shouldPrioritize()) return false
        if (!options.rotationsActive) return player.getDistanceToEntityBox(entity) <= range

        val prediction = entity.currPos.subtract(entity.prevPos).times(2 + predictEnemyPosition.toDouble())
        val boundingBox = entity.hitBox.offset(prediction)
        val (currPos, oldPos) = player.currPos to player.prevPos

        val simPlayer = SimulatedPlayer.fromClientPlayer(RotationUtils.modifiedInput)
        simPlayer.rotationYaw = (currentRotation ?: player.rotation).yaw

        var pos = currPos
        repeat(predictClientMovement) {
            val previousPos = simPlayer.pos
            simPlayer.tick()
            if (predictOnlyWhenOutOfRange) {
                player.setPosAndPrevPos(simPlayer.pos)
                val currDist = player.getDistanceToEntityBox(entity)
                player.setPosAndPrevPos(previousPos)
                val prevDist = player.getDistanceToEntityBox(entity)
                player.setPosAndPrevPos(currPos, oldPos)
                pos = simPlayer.pos
                if (currDist <= range && currDist <= prevDist) return@repeat
            }
            pos = previousPos
        }
        player.setPosAndPrevPos(pos)

        var targetBB = boundingBox
        if (prioritizeClosestPoint) {
            val cp = getClosestPointOnBoundingBox(player.eyes, boundingBox)
            val o = 0.5
            targetBB = AxisAlignedBB(
                (cp.xCoord - o).coerceIn(boundingBox.minX, boundingBox.maxX),
                (cp.yCoord - o).coerceIn(boundingBox.minY, boundingBox.maxY),
                (cp.zCoord - o).coerceIn(boundingBox.minZ, boundingBox.maxZ),
                (cp.xCoord + o).coerceIn(boundingBox.minX, boundingBox.maxX),
                (cp.yCoord + o).coerceIn(boundingBox.minY, boundingBox.maxY),
                (cp.zCoord + o).coerceIn(boundingBox.minZ, boundingBox.maxZ)
            )
        }

        val rotation = searchCenter(
            targetBB, generateSpotBasedOnDistance,
            outBorder && !attackTimer.hasTimePassed(attackDelay / 2),
            randomization, predict = false,
            lookRange = range + scanRange, attackRange = range,
            throughWallsRange = throughWallsRange,
            bodyPoints = listOf(highestBodyPointToTarget, lowestBodyPointToTarget),
            horizontalSearch = horizontalBodySearchRange
        ) ?: run { player.setPosAndPrevPos(currPos, oldPos); return false }

        val finalRotation = when (rotationMode) {
            "Bezier" -> bezierRotationTo(rotation, currentRotation ?: player.rotation, bezierFactor, bezierFactor)
            "NCP" -> rotation
            "Snap" -> if (blockStatus || mc.thePlayer?.isBlocking == true) currentRotation ?: player.rotation else rotation
            else -> rotation
        }

        val randomizedRotation =
            if (rotationMode == "NCP") finalRotation
            else if (rotationRandomization > 0f) {
                Rotation(
                    finalRotation.yaw + (Math.random() * rotationRandomization * 2 - rotationRandomization).toFloat(),
                    finalRotation.pitch + (Math.random() * rotationRandomization * 2 - rotationRandomization).toFloat()
                )
            } else finalRotation

        setTargetRotation(randomizedRotation, options = options)
        player.setPosAndPrevPos(currPos, oldPos)
        return true
    }

    // ===================== HITTABLE =====================

    private fun updateHittable() {
        val eyes = mc.thePlayer.eyes
        val currentRotation = currentRotation ?: mc.thePlayer.rotation
        val target = this.target ?: return
        if (shouldPrioritize()) return

        if (!options.rotationsActive) {
            hittable = mc.thePlayer.getDistanceToEntityBox(target) <= range; return
        }

        var chosenEntity: Entity? = null

        if (raycast) {
            chosenEntity = raycastEntity(range.toDouble(), currentRotation.yaw, currentRotation.pitch) { entity ->
                !livingRaycast || entity is EntityLivingBase && entity !is EntityArmorStand
            }
            if (chosenEntity != null && chosenEntity is EntityLivingBase &&
                (NoFriends.handleEvents() || !(chosenEntity is EntityPlayer && chosenEntity.isClientFriend()))
            ) {
                if (raycastIgnored && target != chosenEntity) this.target = chosenEntity
            }
            hittable = this.target == chosenEntity
        } else {
            hittable = isRotationFaced(target, range.toDouble(), currentRotation)
        }

        var shouldExcept = false
        chosenEntity ?: this.target?.run {
            if (ForwardTrack.handleEvents()) {
                ForwardTrack.includeEntityTruePos(this) {
                    checkIfAimingAtBox(this, currentRotation, eyes, onSuccess = { hittable = true; shouldExcept = true })
                }
            }
        }

        if (!hittable || shouldExcept) return

        val targetToCheck = chosenEntity ?: this.target ?: return
        if (targetToCheck.hitBox.isVecInside(eyes)) return

        var checkNormally = true

        if (Backtrack.handleEvents()) {
            Backtrack.loopThroughBacktrackData(targetToCheck) {
                var result = false
                checkIfAimingAtBox(targetToCheck, currentRotation, eyes,
                    onSuccess = { checkNormally = false; result = true },
                    onFail = { result = false }
                )
                return@loopThroughBacktrackData result
            }
        } else if (ForwardTrack.handleEvents()) {
            ForwardTrack.includeEntityTruePos(targetToCheck) {
                checkIfAimingAtBox(targetToCheck, currentRotation, eyes, onSuccess = { checkNormally = false })
            }
        }

        if (!checkNormally) return

        val intercept = targetToCheck.hitBox.calculateIntercept(
            eyes, eyes + getVectorForRotation(currentRotation) * range.toDouble()
        )
        hittable = isVisible(intercept.hitVec) ||
                mc.thePlayer.getDistanceToEntityBox(targetToCheck) <= throughWallsRange
    }

    // ===================== BLOCKING HELPERS =====================

    private fun blockRaw(check: Boolean, interact: Boolean) {
        if (!check || !blockStatus) {
            if (interact) {
                val tgt = target ?: return
                val player = mc.thePlayer ?: return
                val pe = player.eyes
                val rotation = currentRotation ?: player.rotation
                val mo = tgt.hitBox.calculateIntercept(
                    pe, pe.add(getVectorForRotation(rotation) * maxRange.toDouble())
                )
                if (mo != null) {
                    sendPackets(
                        C02PacketUseEntity(tgt, mo.hitVec - tgt.positionVector),
                        C02PacketUseEntity(tgt, INTERACT)
                    )
                }
            }
            val heldPlayer = mc.thePlayer ?: return
            sendPacket(C08PacketPlayerBlockPlacement(heldPlayer.heldItem))
            blockStatus = true
            renderBlocking = true
        }
    }

    private fun unblockRaw(swingCheck: Boolean) {
        if (blockStatus && (!swingCheck || !swingPacketSent)) {
            sendPacket(C07PacketPlayerDigging(RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN))
            blockStatus = false
            renderBlocking = false
        }
    }

    private fun startBlocking(interactEntity: Entity, interact: Boolean, fake: Boolean = false) {
        val player = mc.thePlayer ?: return
        if (blockStatus && (!uncpAutoBlock || !blinkAutoBlock) || shouldPrioritize()) return
        if (mc.thePlayer.isBlocking) { blockStatus = true; renderBlocking = true; return }
        if (unblockMode == "Empty" && player.inventory.firstEmptyStack !in 0..8) return

        if (!fake) {
            if (!(blockRate > 0 && nextInt(endExclusive = 100) <= blockRate)) return

            if (interact) {
                val pe = player.eyes
                val bb = interactEntity.hitBox
                val (yaw, pitch) = currentRotation ?: player.rotation
                val vec = getVectorForRotation(Rotation(yaw, pitch))
                val lookAt = pe.add(vec * maxRange.toDouble())
                val mo = bb.calculateIntercept(pe, lookAt) ?: return
                sendPackets(
                    C02PacketUseEntity(interactEntity, mo.hitVec - interactEntity.positionVector),
                    C02PacketUseEntity(interactEntity, INTERACT)
                )
            }

            if (switchStartBlock) switchToSlot((SilentHotbar.currentSlot + 1) % 9)
            sendPacket(C08PacketPlayerBlockPlacement(player.heldItem))
            blockStatus = true
        }

        renderBlocking = true
        CPSCounter.registerClick(CPSCounter.MouseButton.RIGHT)
    }

    private fun stopBlocking(forceStop: Boolean = false) {
        val player = mc.thePlayer ?: return
        if (!forceStop) {
            if (blockStatus) {
                when (unblockMode.lowercase()) {
                    "stop" -> sendPacket(C07PacketPlayerDigging(RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN))
                    "switch" -> switchToSlot((SilentHotbar.currentSlot + 1) % 9)
                    "empty" -> player.inventory.firstEmptyStack.takeIf { it in 0..8 }
                        ?.let { switchToSlot(it) }
                        ?: sendPacket(C07PacketPlayerDigging(RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN))
                }
                blockStatus = false
            }
        } else {
            if (blockStatus) sendPacket(C07PacketPlayerDigging(RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN))
            blockStatus = false
        }
        renderBlocking = false
    }

    // ===================== PACKET EVENT =====================

    val onPacket = handler<PacketEvent> { event ->
        val player = mc.thePlayer ?: return@handler
        val packet = event.packet

        if (event.eventType == EventState.SEND) {
            when (packet) {
                is C0APacketAnimation -> swingPacketSent = true
                is C03PacketPlayer -> swingPacketSent = false
            }
        }

        if (autoBlock == "Off" || !blinkAutoBlock || !blinked) return@handler
        if (player.isDead || player.ticksExisted < 20) { BlinkUtils.unblink(); return@handler }
        if (Blink.blinkingSend() || Blink.blinkingReceive()) { BlinkUtils.unblink(); return@handler }

        BlinkUtils.blink(packet, event)
    }

    // ===================== UTILS =====================

    private fun queuePacket(packet: Packet<*>) = packetQueue.add(packet)

    private fun getCurrentHotbarSlot(): Int =
        SilentHotbar.currentSlot.takeIf { it in 0..8 } ?: mc.thePlayer.inventory.currentItem

    private fun checkIfAimingAtBox(
        targetToCheck: Entity, currentRotation: Rotation, eyes: Vec3,
        onSuccess: () -> Unit, onFail: () -> Unit = {}
    ) {
        if (targetToCheck.hitBox.isVecInside(eyes)) { onSuccess(); return }
        val intercept = targetToCheck.hitBox.calculateIntercept(
            eyes, eyes + getVectorForRotation(currentRotation) * range.toDouble()
        )
        if (intercept != null) {
            hittable = isVisible(intercept.hitVec) ||
                    mc.thePlayer.getDistanceToEntityBox(targetToCheck) <= throughWallsRange
            if (hittable) { onSuccess(); return }
        }
        onFail()
    }

    private fun getClosestPointOnBoundingBox(eyes: Vec3, bb: AxisAlignedBB) = Vec3(
        eyes.xCoord.coerceIn(bb.minX, bb.maxX),
        eyes.yCoord.coerceIn(bb.minY, bb.maxY),
        eyes.zCoord.coerceIn(bb.minZ, bb.maxZ)
    )

    private fun ticksSinceClick() = runTimeTicks - (attackTickTimes.lastOrNull()?.second ?: 0)

    private fun shouldDelayClick(currentType: MovingObjectPosition.MovingObjectType): Boolean {
        if (!useHitDelay) return false
        val last = attackTickTimes.lastOrNull()
        return last != null && last.first.typeOfHit != currentType &&
                runTimeTicks - last.second <= hitDelayTicks
    }

    private fun shouldPrioritize(): Boolean = when {
        !onScaffold && (Scaffold.handleEvents() && (Scaffold.placeRotation != null || currentRotation != null) ||
                Tower.handleEvents() && Tower.isTowering) -> true
        !onDestroyBlock && (Fucker.handleEvents() && !Fucker.noHit && Fucker.pos != null &&
                !Fucker.isOwnBed || Nuker.handleEvents()) -> true
        activationSlot && SilentHotbar.currentSlot != preferredSlot - 1 -> true
        else -> false
    }

    private fun switchToSlot(slot: Int) {
        SilentHotbar.selectSlotSilently(this, slot, immediate = true)
        nextTick {
            SilentHotbar.resetSlot(this, true)
        }
    }

    private fun handleFailedSwings() {
        if (!renderBoxOnSwingFail) return
        val box = AxisAlignedBB(0.0, 0.0, 0.0, 0.05, 0.05, 0.05)
        val fadeMs = renderBoxFadeSeconds * 1000L
        val rm = mc.renderManager
        swingFails.removeAll {
            val ts = System.currentTimeMillis() - it.startTime
            val alpha = (0f..255f).lerpWith(1f - (ts.toFloat() / fadeMs).coerceAtMost(1f))
            RenderUtils.drawAxisAlignedBB(box.offset(it.vec3 - rm.renderPos), renderBoxColor.color(a = alpha.roundToInt()))
            ts > fadeMs
        }
    }

    private fun drawAimPointBox() {
        val player = mc.thePlayer ?: return
        val target = this.target ?: return
        if (!renderAimPointBox) return
        val f = aimPointBoxSize.toDouble()
        val box = AxisAlignedBB(0.0, 0.0, 0.0, f, f, f)
        val rm = mc.renderManager
        runWithSimulatedPosition(player, player.interpolatedPosition(player.prevPos)) {
            runWithSimulatedPosition(target, target.interpolatedPosition(target.prevPos)) {
                val rv = player.eyes + getVectorForRotation(
                    serverRotation.lerpWith(currentRotation ?: player.rotation, mc.timer.renderPartialTicks)
                ) * player.getDistanceToEntityBox(target).coerceAtMost(range.toDouble())
                RenderUtils.drawAxisAlignedBB(box.offset(rv - rm.renderPos), aimPointBoxColor)
            }
        }
    }

    // ===================== BEZIER ROTATION =====================

    private fun bezierRotationTo(
        targetRotation: Rotation, currentRotation: Rotation, yawStep: Float, pitchStep: Float
    ): Rotation {
        val ncy = MathHelper.wrapAngleTo180_float(currentRotation.yaw)
        val nty = MathHelper.wrapAngleTo180_float(targetRotation.yaw)
        val yi = getYawDifference(ncy, nty)
        val pi = getPitchDifference(currentRotation.pitch, targetRotation.pitch)
        val c1 = Rotation(ncy + Math.random().toFloat() * yi, currentRotation.pitch + Math.random().toFloat() * pi)
        val c2 = Rotation(ncy + Math.random().toFloat() * yi, currentRotation.pitch + Math.random().toFloat() * pi)
        val c3 = Rotation(ncy + Math.random().toFloat() * yi, currentRotation.pitch + Math.random().toFloat() * pi)
        val sy = bezierBlend(min(yawStep, 1.0f))
        val sp = bezierBlend(min(pitchStep, 1.0f))
        val nr = bezierInterpolate(Rotation(ncy, currentRotation.pitch), c1, c2, c3, Rotation(nty, targetRotation.pitch), sy, sp)
        return Rotation(currentRotation.yaw + (nr.yaw - ncy), currentRotation.pitch + (nr.pitch - currentRotation.pitch))
    }

    private fun bezierBlend(t: Float) = t * t * (3 - 2 * t)

    private fun quarticBezier(t: Float, p0: Float, p1: Float, p2: Float, p3: Float, p4: Float): Float {
        val u = 1 - t
        return p0 * u * u * u * u + 4 * p1 * t * u * u * u + 6 * p2 * t * t * u * u +
                4 * p3 * t * t * t * u + p4 * t * t * t * t
    }

    private fun bezierInterpolate(
        start: Rotation, c1: Rotation, c2: Rotation, c3: Rotation, end: Rotation, yt: Float, pt: Float
    ) = Rotation(
        start.yaw + quarticBezier(yt, 0f, getYawDifference(start.yaw, c1.yaw),
            getYawDifference(start.yaw, c2.yaw), getYawDifference(start.yaw, c3.yaw), getYawDifference(start.yaw, end.yaw)),
        quarticBezier(pt, start.pitch, c1.pitch, c2.pitch, c3.pitch, end.pitch)
    )

    private fun getYawDifference(s: Float, e: Float): Float {
        var d = e - s
        if (abs(d) > 180) { d = (d + 360) % 360; if (d > 180) d -= 360 }
        return d
    }

    private fun getPitchDifference(s: Float, e: Float) = e - s

    // ===================== PROPERTIES =====================

    private val cancelRun
        inline get() = mc.thePlayer.isSpectator || !isAlive(mc.thePlayer) ||
                noConsumeAttack == "NoRotation" && isConsumingItem()

    private fun isAlive(entity: EntityLivingBase) = entity.isEntityAlive && entity.health > 0

    private val canBlock get() = cachedCanBlock

    private val maxRange get() = max(range + scanRange, throughWallsRange)

    private fun getRange(entity: Entity) =
        (if (mc.thePlayer.getDistanceToEntityBox(entity) >= throughWallsRange)
            range + scanRange else throughWallsRange) -
                if (mc.thePlayer.isSprinting) rangeSprintReduction else 0F

    override val tag get() = targetMode

    val isBlockingChestAura get() = handleEvents() && target != null
}

data class SwingFailData(val vec3: Vec3, val startTime: Long)
