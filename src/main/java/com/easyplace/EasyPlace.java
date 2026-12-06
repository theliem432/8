package com.easyplace;

import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.DoubleSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.AnvilBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.ComparatorBlock;
import net.minecraft.block.CraftingTableBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.NoteBlock;
import net.minecraft.block.RepeaterBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerInputC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.state.property.Property;
import net.minecraft.util.Hand;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;

import static meteordevelopment.meteorclient.MeteorClient.mc;

/**
 * Easy Place: tu dat block theo schematic Litematica dang chon.
 *
 * Quy tac cua module (de hanh vi giong nguoi choi that):
 *  - chi dat trong tam voi (range), co block ben canh de tua vao;
 *  - huong nhin gui len server luon TRUNG diem click (tia nhin that su cham vao mat block do);
 *  - huong block (facing/axis/half...) duoc tinh bang chinh ham dat block cua game, voi huong nhin do.
 * Neu khong co goc nhin hop le de ra dung huong block thi module bo qua vi tri do (khong "ep" huong).
 */
public class EasyPlace extends Module {
    /** Cac property quyet dinh huong block, thu tu dat block cua game se quyet dinh gia tri. */
    private static final Set<String> ORIENTATION = Set.of("facing", "axis", "half", "face");
    /** Diem mau tren mat block (0..1), diem giua truoc. */
    private static final double[] SAMPLES = {0.5, 0.3, 0.7, 0.15, 0.85, 0.4, 0.6};

    private final SettingGroup sg = settings.getDefaultGroup();

    private final Setting<Double> range = sg.add(new DoubleSetting.Builder()
            .name("range")
            .description("Tam dat block (block). Vanilla toi da 4.5.")
            .defaultValue(4.5)
            .min(1)
            .max(6)
            .build());

    private final Setting<Integer> delay = sg.add(new IntSetting.Builder()
            .name("delay")
            .description("So tick nghi giua hai lan dat.")
            .defaultValue(1)
            .min(0)
            .sliderMax(10)
            .build());

    private final Setting<Integer> perTick = sg.add(new IntSetting.Builder()
            .name("blocks-per-tick")
            .description("So block toi da moi lan dat.")
            .defaultValue(1)
            .min(1)
            .sliderMax(4)
            .build());

    private final Setting<Boolean> rotate = sg.add(new BoolSetting.Builder()
            .name("rotate")
            .description("Gui huong nhin ve phia diem click truoc khi dat (khong quay camera).")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> sneakInteractive = sg.add(new BoolSetting.Builder()
            .name("sneak-on-interactive")
            .description("Tu cui khi dat len block co tuong tac (ruong, lo nung, hopper, cua...).")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> turnCamera = sg.add(new BoolSetting.Builder()
            .name("turn-camera")
            .description("Quay camera that ve phia diem click khi dat (thay vi chi gui goi tin huong nhin).")
            .defaultValue(false)
            .build());

    private final Setting<Boolean> hints = sg.add(new BoolSetting.Builder()
            .name("orientation-hints")
            .description("Khi khong dat duoc dung huong (observer, piston, dispenser...), bao can nhin/dung o huong nao.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> swing = sg.add(new BoolSetting.Builder()
            .name("swing")
            .description("Vung tay khi dat.")
            .defaultValue(true)
            .build());

    private final Setting<Boolean> feedback = sg.add(new BoolSetting.Builder()
            .name("chat-feedback")
            .description("Bao thieu vat pham trong hotbar.")
            .defaultValue(true)
            .build());

    private int timer;
    private int placed;
    private Item lastMissing;
    /** Vi tri vua khong tim duoc cach dat: bo qua tam thoi de do ton CPU. */
    private final Map<BlockPos, Integer> skip = new HashMap<>();
    private final java.util.Set<BlockPos> hinted = new HashSet<>();

    public EasyPlace() {
        super(EasyPlaceAddon.CATEGORY, "easy-place", "Tu dat block theo schematic Litematica dang chon.");
    }

    @Override
    public void onActivate() {
        timer = 0;
        placed = 0;
        lastMissing = null;
        skip.clear();
        hinted.clear();
    }

    @Override
    public String getInfoString() {
        return Integer.toString(placed);
    }

    @EventHandler
    private void onTick(TickEvent.Pre event) {
        if (mc.player == null || mc.world == null || mc.interactionManager == null || mc.getNetworkHandler() == null) {
            return;
        }
        skip.replaceAll((k, v) -> v - 1);
        skip.values().removeIf(v -> v <= 0);

        if (timer > 0) {
            timer--;
            return;
        }

        LitematicaBridge.Region region = LitematicaBridge.getSelectedRegion();
        var schematic = LitematicaBridge.getSchematicWorld();
        if (region == null || schematic == null) {
            return;
        }

        Vec3d eye = mc.player.getEyePos();
        double r = range.get();
        int x0 = Math.max(region.minX(), (int) Math.floor(eye.x - r));
        int x1 = Math.min(region.maxX(), (int) Math.ceil(eye.x + r));
        int y0 = Math.max(region.minY(), (int) Math.floor(eye.y - r));
        int y1 = Math.min(region.maxY(), (int) Math.ceil(eye.y + r));
        int z0 = Math.max(region.minZ(), (int) Math.floor(eye.z - r));
        int z1 = Math.min(region.maxZ(), (int) Math.ceil(eye.z + r));

        List<BlockPos> targets = new ArrayList<>();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState want = schematic.getBlockState(pos);
                    if (want.isAir() || want.getBlock() instanceof FluidBlock) continue;
                    if (want.getBlock() instanceof SlabBlock && want.get(SlabBlock.TYPE) == SlabType.DOUBLE) continue;
                    if (want.getBlock().asItem() == Items.AIR) continue;
                    BlockState have = mc.world.getBlockState(pos);
                    if (!have.isReplaceable()) continue;
                    if (!mc.world.canPlace(want, pos, ShapeContext.of(mc.player))) continue;
                    if (eye.squaredDistanceTo(Vec3d.ofCenter(pos)) > (r + 1) * (r + 1)) continue;
                    targets.add(pos);
                }
            }
        }
        // Xay tu duoi len, gan truoc
        targets.sort(Comparator.<BlockPos>comparingInt(BlockPos::getY)
                .thenComparingDouble(p -> eye.squaredDistanceTo(Vec3d.ofCenter(p))));

        int done = 0;
        for (BlockPos pos : targets) {
            if (done >= perTick.get()) break;
            if (skip.containsKey(pos)) continue;
            BlockState want = schematic.getBlockState(pos);
            Item item = want.getBlock().asItem();

            FindItemResult slot = InvUtils.findInHotbar(item);
            if (!slot.found()) {
                if (feedback.get() && lastMissing != item) {
                    lastMissing = item;
                    info("Thieu " + item.getName().getString() + " trong hotbar.");
                }
                continue;
            }

            Plan plan = findPlan(pos, want, item, eye);
            if (plan == null) {
                skip.put(pos, 20);
                if (hints.get()) hint(pos, want, item);
                continue;
            }

            execute(plan, slot);
            placed++;
            done++;
        }

        if (done > 0) {
            timer = delay.get();
        }
    }

    private record Plan(BlockPos support, Direction face, Vec3d hit, float yaw, float pitch) {}

    /** Tim (block tua, mat, diem click) sao cho tia nhin that cham vao mat do va block ra dung huong. */
    private Plan findPlan(BlockPos pos, BlockState want, Item item, Vec3d eye) {
        ItemStack stack = new ItemStack(item);
        double r = range.get();

        for (Direction d : Direction.values()) {
            BlockPos support = pos.offset(d);
            BlockState ss = mc.world.getBlockState(support);
            if (ss.isAir() || ss.isReplaceable()) continue;
            Direction face = d.getOpposite(); // mat cua block tua huong ve pos

            for (double u : SAMPLES) {
                for (double v : SAMPLES) {
                    Vec3d hit = pointOnFace(support, face, u, v);
                    if (eye.distanceTo(hit) > r) continue;
                    if (!rayHitsFace(eye, hit, support, face)) continue;

                    double dx = hit.x - eye.x;
                    double dy = hit.y - eye.y;
                    double dz = hit.z - eye.z;
                    double horiz = Math.sqrt(dx * dx + dz * dz);
                    float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
                    float pitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));
                    pitch = Math.max(-90f, Math.min(90f, pitch));

                    if (producesWantedState(want, support, face, hit, yaw, pitch, stack)) {
                        return new Plan(support, face, hit, yaw, pitch);
                    }
                }
            }
        }
        return null;
    }

    /** Neu khong co goc nhin hop le: thu 6 huong nhin chinh de bao nguoi choi can nhin/dung o dau. */
    private void hint(BlockPos pos, BlockState want, Item item) {
        if (!hinted.add(pos)) return;
        ItemStack stack = new ItemStack(item);
        String name = want.getBlock().getName().getString();
        String where = pos.getX() + " " + pos.getY() + " " + pos.getZ();

        boolean hasSupport = false;
        for (Direction d : Direction.values()) {
            BlockPos support = pos.offset(d);
            BlockState ss = mc.world.getBlockState(support);
            if (ss.isAir() || ss.isReplaceable()) continue;
            hasSupport = true;
            Direction face = d.getOpposite();
            Vec3d hit = pointOnFace(support, face, 0.5, 0.5);

            List<String> ok = new ArrayList<>();
            for (Direction look : Direction.values()) {
                float yaw = switch (look) {
                    case WEST -> 90f;
                    case NORTH -> 180f;
                    case EAST -> -90f;
                    default -> 0f;
                };
                float pitch = look == Direction.UP ? -90f : look == Direction.DOWN ? 90f : 0f;
                if (producesWantedState(want, support, face, hit, yaw, pitch, stack)) {
                    ok.add(look.getName());
                }
            }
            if (!ok.isEmpty()) {
                if (feedback.get()) {
                    info(name + " tai " + where + ": can nhin ve huong " + String.join("/", ok)
                            + " (dung phia nguoc lai) de ra dung huong.");
                }
                return;
            }
        }
        if (feedback.get()) {
            info(name + " tai " + where + (hasSupport
                    ? ": khong co huong nhin nao dat ra dung huong tu cac mat tua hien co."
                    : ": chua co block nao ben canh de tua vao."));
        }
    }

    private static Vec3d pointOnFace(BlockPos support, Direction face, double u, double v) {
        Vec3d c = Vec3d.ofCenter(support);
        double ox = 0, oy = 0, oz = 0;
        switch (face.getAxis()) {
            case X -> {
                ox = 0.5 * face.getOffsetX();
                oy = u - 0.5;
                oz = v - 0.5;
            }
            case Y -> {
                oy = 0.5 * face.getOffsetY();
                ox = u - 0.5;
                oz = v - 0.5;
            }
            case Z -> {
                oz = 0.5 * face.getOffsetZ();
                ox = u - 0.5;
                oy = v - 0.5;
            }
        }
        return c.add(ox, oy, oz);
    }

    /** Tia tu mat toi diem click co that su cham vao dung mat cua block tua khong (khong bi che). */
    private static boolean rayHitsFace(Vec3d eye, Vec3d hit, BlockPos support, Direction face) {
        Vec3d dir = hit.subtract(eye).normalize();
        Vec3d end = hit.add(dir.multiply(0.1));
        BlockHitResult res = mc.world.raycast(new RaycastContext(
                eye, end, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, mc.player));
        return res.getType() == HitResult.Type.BLOCK
                && res.getBlockPos().equals(support)
                && res.getSide() == face;
    }

    /** Hoi chinh game: voi huong nhin nay, block dat ra co dung huong schematic khong? */
    private static boolean producesWantedState(BlockState want, BlockPos support, Direction face, Vec3d hit,
                                               float yaw, float pitch, ItemStack stack) {
        float oldYaw = mc.player.getYaw();
        float oldPitch = mc.player.getPitch();
        mc.player.setYaw(yaw);
        mc.player.setPitch(pitch);
        try {
            BlockHitResult bhr = new BlockHitResult(hit, face, support, false);
            ItemPlacementContext ctx = new ItemPlacementContext(mc.player, Hand.MAIN_HAND, stack, bhr);
            if (!ctx.canPlace()) return false;
            BlockState got = want.getBlock().getPlacementState(ctx);
            if (got == null) return false;
            return sameOrientation(want, got);
        } finally {
            mc.player.setYaw(oldYaw);
            mc.player.setPitch(oldPitch);
        }
    }

    private static boolean sameOrientation(BlockState want, BlockState got) {
        boolean slab = want.getBlock() instanceof SlabBlock;
        for (Property<?> p : want.getProperties()) {
            String name = p.getName();
            if (ORIENTATION.contains(name) || (slab && name.equals("type"))) {
                Object a = want.get(p);
                Object b = got.get(p);
                if (!a.equals(b)) return false;
            }
        }
        return true;
    }

    private void execute(Plan plan, FindItemResult slot) {
        BlockState supportState = mc.world.getBlockState(plan.support());
        boolean sneak = sneakInteractive.get() && isInteractive(supportState);

        if (sneak) {
            mc.getNetworkHandler().sendPacket(new PlayerInputC2SPacket(
                    new PlayerInput(false, false, false, false, false, true, false)));
        }

        InvUtils.swap(slot.slot(), true);

        if (rotate.get()) {
            mc.getNetworkHandler().sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                    plan.yaw(), plan.pitch(), mc.player.isOnGround(), mc.player.horizontalCollision));
        }

        if (turnCamera.get()) {
            mc.player.setYaw(plan.yaw());
            mc.player.setPitch(plan.pitch());
        }

        BlockHitResult hit = new BlockHitResult(plan.hit(), plan.face(), plan.support(), false);
        mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
        if (swing.get()) mc.player.swingHand(Hand.MAIN_HAND);

        InvUtils.swapBack();

        if (sneak) {
            mc.getNetworkHandler().sendPacket(new PlayerInputC2SPacket(
                    new PlayerInput(false, false, false, false, false, false, false)));
        }
    }

    private static boolean isInteractive(BlockState s) {
        var b = s.getBlock();
        return s.hasBlockEntity()
                || b instanceof CraftingTableBlock || b instanceof AnvilBlock || b instanceof DoorBlock
                || b instanceof TrapdoorBlock || b instanceof FenceGateBlock || b instanceof ButtonBlock
                || b instanceof LeverBlock || b instanceof NoteBlock || b instanceof BedBlock
                || b instanceof RepeaterBlock || b instanceof ComparatorBlock;
    }
}
