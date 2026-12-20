package top.likoslupus.databench.client.compat

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen

val Minecraft.currentScreen: Screen?
    get() = screen

fun Minecraft.showScreen(next: Screen?) {
    setScreen(next)
}
