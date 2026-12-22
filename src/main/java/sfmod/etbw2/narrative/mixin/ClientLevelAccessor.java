package sfmod.etbw2.narrative.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 2.6.4：影子世界演示实体注入通道。
 *
 * <p>{@link ClientLevel#addEntity(int, Entity)} 是 private（仅原版
 * {@code ClientPacketListener} 调用），影子世界远程实拍段（plot1 渊影巨魔段）
 * 需要把服务端实体的客户端副本注入影子 {@code ClientLevel}，使其随影子地形
 * 一并被 {@code LevelRenderer} 渲染。用 Invoker 暴露原方法，语义与原版
 * handleAddEntity 的实体登记路径完全一致（含 per-entity tracking 起始）。</p>
 */
@Mixin(ClientLevel.class)
public interface ClientLevelAccessor {

    @Invoker("addEntity")
    void etbw2nar$invokeAddEntity(int id, Entity entity);
}
