package com.paperzhan.zjs.content

import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3

/**
 * 纸牌：把带字的 PNG 贴到一块 3D 薄片上。
 *
 * 为什么不用 2D 文字：实机验证 6.1.9 的 AttachmentPanel 在 volumetric 容器里整块不显示
 * （背景和文字都出不来，射线也打不中），所以标题、操作提示这类"必须有字"的地方
 * 一律烘成纹理贴 3D 平面——每个牌子 1 个 draw call，远景近景都清晰。
 */
object PaperLabel {

    /** @param asset assets 内的相对路径，如 "ui/plate_hint.png"（SDK 会自己补 asset:// 前缀） */
    fun create(
        asset: String,
        width: Float,
        height: Float,
        position: Vector3,
        euler: EulerAngles? = null,
        masked: Boolean = false,
    ): ModelEntity {
        val path = asset.removePrefix("asset://")
        val texture = TextureResource.load(path, LoadType.FROM_ASSETS)
        val material = PhysicallyBasedMaterial.create(if (masked) BlendingMode.MASKED else BlendingMode.OPAQUE).apply {
            // MASKED 的默认阈值是 0，透明像素不会被丢弃，纸片会渲染成一整块黑底
            if (masked) setOpacityThreshold(0.5f)
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setMetallic(0f)
            setRoughness(0.9f)
            setBaseColorTexture(texture)
        }
        val mesh = MeshResource.createPlane(width, height, 0f)
        val entity = ModelEntity(mesh = mesh, material = material)
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(position)
            euler?.let { setEulerAngles(it) }
        }
        return entity
    }
}