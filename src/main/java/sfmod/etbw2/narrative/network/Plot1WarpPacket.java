package sfmod.etbw2.narrative.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;
import sfmod.etbw2.narrative.client.CutsceneClient;

import java.util.function.Supplier;

/**
 * 服务端 → 客户端：plot1 跨维度「客户端主导传送 + 黑幕覆盖」的幕布指令（2.2.8_pre8）。
 *
 * <p>照抄 etbw4 build 14009 的无缝机制：真跨维度传送不再由服务端墙钟硬触发，而是
 * 客户端在黑幕 100% 盖满、输入锁铁定 true 后发 C2S 请求，服务端收到才 teleportTo。
 * 本包是三段握手的服务端→客户端部分：</p>
 * <ul>
 *   <li>{@code ENGAGE}：服务端挂幕（传送时刻前 ~0.45s），客户端开始盖黑幕→满→发请求。</li>
 *   <li>{@code LAND}：服务端已 teleportTo，携带落点；客户端保持满幕、等区块就绪→渐亮。</li>
 *   <li>{@code ABORT}：传送失败/收尾，客户端撤幕。</li>
 * </ul>
 *
 * <p>{@code token} 防串场（与服务端本场记录的 token 一致才采信）；{@code stage} 仅去程
 * （森林进=1、BOSS 进=2）。追加在注册表末尾，协议号保持 "5"。</p>
 */
public final class Plot1WarpPacket {

    public static final byte ACTION_ENGAGE = 1;
    public static final byte ACTION_LAND = 2;
    public static final byte ACTION_ABORT = 3;

    /** 去程套幕：BOSS 去程（森林去程 pre20 起改顺切、不套幕）。 */
    public static final int STAGE_TROLL_ENTER = 2;
    /** pre20：森林段回程套幕——7.9s 起渐黑→切回主世界→渐亮。 */
    public static final int STAGE_FOREST_LEAVE = 3;
    /** 跳过/收尾时补发的落地信号（客户端据此快渐亮；不对应挂幕阶段）。 */
    public static final int STAGE_SKIP = 5;
    /** @deprecated pre20 起森林去程改顺切（影子渲染不传送玩家），不再挂幕。 */
    @Deprecated
    public static final int STAGE_FOREST_ENTER = 1;

    private final byte action;
    private final int token;
    private final int stage;
    private final double x;
    private final double y;
    private final double z;
    /** pre12：LAND 携带的新维度相机锚点实体 id（-1=不变/无）；跨维度重建后同步给客户端。 */
    private final int cameraEntityId;
    /**
     * 2.3.1：LAND 携带的<b>目标维度</b> id（如 {@code shadowlands:shadow_forest}）；
     * null / 空串表示不带（ENGAGE / ABORT / SKIP）。
     * 客户端揭幕前校验 {@code MC.level.dimension()} 已切到该维度（原版 respawn 完成），
     * 解决「揭幕后画面仍是旧维度」——不再触碰 LevelRenderer，对 Embeddium 零干预。
     */
    private final String dimensionId;

    public Plot1WarpPacket(byte action, int token, int stage, double x, double y, double z) {
        this(action, token, stage, x, y, z, -1);
    }

    public Plot1WarpPacket(byte action, int token, int stage, double x, double y, double z, int cameraEntityId) {
        this(action, token, stage, x, y, z, cameraEntityId, null);
    }

    public Plot1WarpPacket(byte action, int token, int stage, double x, double y, double z,
                           int cameraEntityId, String dimensionId) {
        this.action = action;
        this.token = token;
        this.stage = stage;
        this.x = x;
        this.y = y;
        this.z = z;
        this.cameraEntityId = cameraEntityId;
        this.dimensionId = (dimensionId == null || dimensionId.isEmpty()) ? null : dimensionId;
    }

    public byte action() {
        return action;
    }

    public int token() {
        return token;
    }

    public int stage() {
        return stage;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public int cameraEntityId() {
        return cameraEntityId;
    }

    /** 2.3.1：目标维度 id（如 {@code shadowlands:shadow_forest}），不带则为 null。 */
    public String dimensionId() {
        return dimensionId;
    }

    public void encode(FriendlyByteBuf buf) {
        buf.writeByte(action);
        buf.writeInt(token);
        buf.writeInt(stage);
        buf.writeDouble(x);
        buf.writeDouble(y);
        buf.writeDouble(z);
        buf.writeVarInt(cameraEntityId);
        // 2.3.1：目标维度（null → ""），追加在包尾，encode/decode 对称。
        buf.writeUtf(dimensionId == null ? "" : dimensionId);
    }

    public static Plot1WarpPacket decode(FriendlyByteBuf buf) {
        byte action = buf.readByte();
        int token = buf.readInt();
        int stage = buf.readInt();
        double x = buf.readDouble();
        double y = buf.readDouble();
        double z = buf.readDouble();
        int cameraEntityId = buf.readVarInt();
        String dimensionId = buf.readUtf();
        return new Plot1WarpPacket(action, token, stage, x, y, z, cameraEntityId, dimensionId);
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> CutsceneClient.onWarpPacket(this)));
        ctx.get().setPacketHandled(true);
    }
}
