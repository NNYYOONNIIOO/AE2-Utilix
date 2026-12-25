package com.ae2utilix.block;

import appeng.block.storage.BlockIOPort;
import appeng.util.Platform;
import com.ae2utilix.AE2Utilix;
import net.minecraft.block.Block;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.common.property.ExtendedBlockState;
import net.minecraftforge.common.property.IExtendedBlockState;
import net.minecraftforge.common.property.IUnlistedProperty;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;
import java.util.List;

public final class BlockW2WIOPort extends BlockIOPort {
    public static final int GUI_ID = 40;
    // A render snapshot, not 3^6 listed block states or a live tile on the render thread.
    public static final IUnlistedProperty<Integer> PORTS = new IUnlistedProperty<Integer>() {
        public String getName() { return "ports"; }
        public boolean isValid(Integer value) { return value != null; }
        public Class<Integer> getType() { return Integer.class; }
        public String valueToString(Integer value) { return value.toString(); }
    };

    public BlockW2WIOPort() {
        setRegistryName(AE2Utilix.MODID, "w2w_io_port");
        setUnlocalizedName(AE2Utilix.MODID + ".w2w_io_port");
        setCreativeTab(AE2Utilix.AE2_UTILIX_TAB);
        setTileEntity(TileW2WIOPort.class);
    }

    @Override
    public IBlockState getActualState(IBlockState state, IBlockAccess world, BlockPos pos) {
        TileW2WIOPort tile = getTileEntity(world, pos);
        return state.withProperty(POWERED, tile != null && tile.isPowered());
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new ExtendedBlockState(this, getAEStates(), new IUnlistedProperty<?>[] { FORWARD, UP, PORTS });
    }

    @Override
    public IBlockState getExtendedState(IBlockState state, IBlockAccess world, BlockPos pos) {
        TileW2WIOPort tile = getTileEntity(world, pos);
        if (tile == null || !(state instanceof IExtendedBlockState)) return state;
        return ((IExtendedBlockState) state).withProperty(FORWARD, tile.getForward())
                .withProperty(UP, tile.getUp()).withProperty(PORTS, tile.renderState());
    }

    @Override
    public boolean rotateBlock(World world, BlockPos pos, EnumFacing axis) {
        TileW2WIOPort tile = getTileEntity(world, pos);
        if (tile == null) return false;
        EnumFacing forward = Platform.rotateAround(tile.getForward(), axis);
        EnumFacing up = forward.getAxis().isVertical() ? Platform.rotateAround(tile.getUp(), axis) : EnumFacing.UP;
        if (forward == tile.getForward() && up == tile.getUp()) return false;
        tile.setOrientation(forward, up);
        return true;
    }

    @Override
    public boolean onActivated(World world, BlockPos pos, EntityPlayer player, EnumHand hand,
                               @Nullable ItemStack held, EnumFacing side, float hitX, float hitY, float hitZ) {
        if (player.isSneaking() || (held != null && Platform.isWrench(player, held, pos))) return false;
        TileW2WIOPort tile = getTileEntity(world, pos);
        if (tile == null) return false;
        if (!world.isRemote && tile.canConfigure(player)) {
            player.openGui(AE2Utilix.INSTANCE, GUI_ID, world, pos.getX(), pos.getY(), pos.getZ());
        }
        return true;
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block neighbor, BlockPos from) {
        if (!world.isRemote) {
            TileW2WIOPort tile = getTileEntity(world, pos);
            if (tile != null) tile.redstoneChanged();
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, @Nullable World world, List<String> lines, ITooltipFlag flags) {
        lines.add(I18n.format("ae2_utilix.w2w_io_port.transfer"));
        lines.add(I18n.format("ae2_utilix.w2w_io_port.supply"));
    }
}
