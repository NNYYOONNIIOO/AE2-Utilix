package com.ae2utilix.ae2_utilix.block;

import ae2.api.orientation.IOrientationStrategy;
import ae2.api.orientation.OrientationStrategies;
import ae2.block.AEBaseTileBlock;
import ae2.util.InteractionUtil;
import com.ae2utilix.ae2_utilix.AE2Utilix;
import com.ae2utilix.ae2_utilix.proxy.CommonProxy;
import net.minecraft.block.Block;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.properties.PropertyBool;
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

import java.util.List;

public final class BlockW2WIOPort extends AEBaseTileBlock<TileW2WIOPort> {
    public static final String ID = "w2w_io_port";
    private static final PropertyBool POWERED = PropertyBool.create("powered");
    // One render snapshot instead of 3^6 listed states or a live tile on the render thread.
    public static final IUnlistedProperty<Integer> PORTS = new IUnlistedProperty<>() {
        public String getName() { return "ports"; }
        public boolean isValid(Integer value) { return value != null; }
        public Class<Integer> getType() { return Integer.class; }
        public String valueToString(Integer value) { return value.toString(); }
    };
    public static final BlockW2WIOPort INSTANCE = new BlockW2WIOPort();

    private BlockW2WIOPort() {
        super(Material.IRON);
        setHardness(2.2F);
        setResistance(11.0F);
        setTileEntity(TileW2WIOPort.class);
        setDefaultState(getOrientationStrategy().setOrientation(blockState.getBaseState(), EnumFacing.NORTH, 0)
                .withProperty(POWERED, false));
    }

    @Override
    public IOrientationStrategy getOrientationStrategy() { return OrientationStrategies.full(); }

    @Override
    protected BlockStateContainer createBlockState() {
        return new ExtendedBlockState(this,
                new IProperty<?>[] {BlockDirectional.FACING, IOrientationStrategy.SPIN, POWERED},
                new IUnlistedProperty<?>[] {FORWARD, UP, PORTS});
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return super.getMetaFromState(state) | (state.getValue(POWERED) ? 8 : 0);
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return super.getStateFromMeta(meta).withProperty(POWERED, (meta & 8) != 0);
    }

    @Override
    protected IBlockState updateBlockStateFromTileEntity(IBlockState state, TileW2WIOPort port) {
        return state.withProperty(POWERED, port.isPowered());
    }

    @Override
    public IBlockState getExtendedState(IBlockState state, IBlockAccess world, BlockPos pos) {
        TileW2WIOPort port = getTileEntity(world, pos);
        if (port == null || !(state instanceof IExtendedBlockState ext)) return state;
        return ext.withProperty(FORWARD, port.getForward()).withProperty(UP, port.getUp())
                .withProperty(PORTS, port.worldModes());
    }

    @Override
    public boolean rotateBlock(World world, BlockPos pos, EnumFacing axis) {
        TileW2WIOPort port = getTileEntity(world, pos);
        if (port == null) return false;
        var before = port.getOrientation();
        var rotation = before.rotateClockwiseAround(axis);
        port.setOrientation(rotation.rotate(EnumFacing.NORTH), rotation.rotate(EnumFacing.UP));
        return port.getOrientation() != before;
    }

    @Override
    public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player,
                                    EnumHand hand, EnumFacing side, float hitX, float hitY, float hitZ) {
        if (super.onBlockActivated(world, pos, state, player, hand, side, hitX, hitY, hitZ)) return true;
        if (player.isSneaking() || InteractionUtil.isWrench(player, player.getHeldItem(hand), pos, state)) return false;
        TileW2WIOPort port = getTileEntity(world, pos);
        if (port == null) return false;
        if (!world.isRemote && port.canConfigure(player)) {
            player.openGui(AE2Utilix.INSTANCE, CommonProxy.GUI_W2W_IO_PORT, world, pos.getX(), pos.getY(), pos.getZ());
        }
        return true;
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block neighbor, BlockPos from) {
        super.neighborChanged(state, world, pos, neighbor, from);
        if (!world.isRemote) {
            TileW2WIOPort port = getTileEntity(world, pos);
            if (port != null) port.redstoneChanged();
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected void addCheckedInformation(ItemStack stack, World world, List<String> lines, ITooltipFlag flags) {
        lines.add(I18n.format("ae2_utilix.w2w_io_port.transfer"));
        lines.add(I18n.format("ae2_utilix.w2w_io_port.supply"));
    }
}
