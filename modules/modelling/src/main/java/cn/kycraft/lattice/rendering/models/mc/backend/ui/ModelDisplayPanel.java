package cn.kycraft.lattice.rendering.models.mc.backend.ui;

import cn.kycraft.lattice.rendering.models.mc.scene.*;
import cn.kycraft.lattice.rendering.models.mc.scene.display.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.AbstractContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.network.chat.Component;
import java.util.*;
import java.util.function.Consumer;

/**
 * Reusable panel for one model display. It renders layer controls and source block counts in
 * its host's GUI coordinate system and borrows its target and widgets' rendering resources.
 */
public final class ModelDisplayPanel extends AbstractContainerEventHandler implements Renderable, LayoutElement {
    private final ModelDisplayTarget target;
    private final int width,height;
    private int x,y,index,scroll;
    private final List<AbstractWidget> widgets=new ArrayList<>();
    /**
     * Builds the control buttons, selects the last available layer, and fixes the panel's dimensions.
     * @param target model whose layer layout and stacking controller the controls modify
     * @param width panel width in logical pixels, at least 240
     * @param height panel height in logical pixels, at least 130
     * @throws IllegalArgumentException when the panel is smaller than the minimum size
     * @throws NullPointerException when the target is null
     */
    public ModelDisplayPanel(ModelDisplayTarget target,int width,int height) {
        if(width<240||height<130)throw new IllegalArgumentException("Panel requires at least 240x130 pixels");
        this.target=Objects.requireNonNull(target);this.width=width;this.height=height;
        index=Math.max(0,target.coordinates().size()-1);
        button("Play / 重播",8,24,90,()->{
            target.layers(LayerLayout.ASSEMBLED.axis(target.layers().axis()).separation(target.layers().separation()));target.stacking().play();
        });
        button("Pause / 继续",102,24,width-110,()->{if(target.stacking().state()==LayerStackAnimation.State.PAUSED)target.stacking().resume();else target.stacking().pause();});
        button("<",8,48,30,()->select(-1));button(">",42,48,30,()->select(1));
        button("All",76,48,44,()->{target.stacking().showAll();target.layers(LayerLayout.ASSEMBLED.axis(target.layers().axis()).separation(target.layers().separation()));});
        button("Axis",124,48,50,()->{
            var axis=LayerLayout.Axis.values()[(target.layers().axis().ordinal()+1)%3];
            target.layers(LayerLayout.ASSEMBLED.axis(axis));index=Math.max(0,target.coordinates().size()-1);scroll=0;
        });
        button("Explode",178,48,width-186,()->target.layers(target.layers().separation(target.layers().separation()==0?1:0)));
        button("Speed",8,72,90,()->{double old=target.stacking().secondsPerLayer();target.stacking().secondsPerLayer(old>.3?.15:old>.1?.6:.35);});
        button("Stack / slice",102,72,width-110,()->{
            int layer=currentLayer();boolean slice=target.layers().firstLayer()==target.layers().lastLayer();
            target.stacking().showAll();target.layers(target.layers().range(slice?Integer.MIN_VALUE:layer,layer));
        });
    }
    private void button(String label,int px,int py,int w,Runnable action) {
        widgets.add(Button.builder(Component.literal(label),b->action.run()).bounds(px,py,w,20).build());
    }
    /**
     * Resolves a layer index to a source coordinate. Animated displays follow the controller's
     * current progress; completed displays use the selection clamped to the available coordinates.
     * @return source layer coordinate, or zero when the source has no layers
     */
    public int currentLayer() {
        var layers=target.coordinates();if(layers.isEmpty())return 0;
        if(target.stacking().state()!=LayerStackAnimation.State.COMPLETE) {
            int next=Math.min(layers.size()-1,(int)target.stacking().progress(1));return layers.get(next);
        }
        index=Math.clamp(index,0,layers.size()-1);return layers.get(index);
    }
    private void select(int step) {
        if(target.coordinates().isEmpty())return;
        index=Math.clamp(index+step,0,target.coordinates().size()-1);scroll=0;
        target.stacking().showAll();target.layers(target.layers().range(Integer.MIN_VALUE,currentLayer()));
    }
    /**
     * Exposes the panel's existing buttons to GUI event dispatch in layout order.
     * @return the live widget list used by the panel
     */
    @Override public List<? extends GuiEventListener> children() { return widgets; }
    /**
     * Draws the controls and the selected layer's block counts. Rows are sorted by resource id and
     * limited to the panel height; layout can be scaled by the calling screen or world canvas.
     * @param graphics GUI context for panel-local drawing
     * @param mouseX horizontal cursor position in the panel host's coordinates
     * @param mouseY vertical cursor position in the panel host's coordinates
     * @param partial partial tick forwarded when rendering child widgets
     */
    @Override public void render(GuiGraphics graphics,int mouseX,int mouseY,float partial) {
        var font=Minecraft.getInstance().font;
        graphics.fill(x,y,x+width,y+height,0xEF121B27);
        graphics.drawString(font,"Layers / 分层  "+target.layers().axis()+"  "+target.stacking().state(),x+8,y+8,0xFFE8F5FF);
        for(var widget:widgets)widget.render(graphics,mouseX,mouseY,partial);
        var counts=target.statistics().getOrDefault(currentLayer(),Map.of());
        int total=counts.values().stream().mapToInt(Integer::intValue).sum();
        graphics.drawString(font,"Layer "+currentLayer()+" | "+total+" blocks | "+counts.size()+" types",x+8,y+98,0xFFB8CBE0);
        var rows=counts.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList();
        int visible=Math.max(0,(height-116)/12);scroll=Math.clamp(scroll,0,Math.max(0,rows.size()-visible));
        // Limit rows and text in panel-local space. A screen-space scissor would be wrong when
        // a host scales/translates this panel, and a world canvas already clips its whole surface.
        for(int i=scroll;i<Math.min(rows.size(),scroll+visible);i++) {
            var row=rows.get(i);String number=" x"+row.getValue();
            String name=font.plainSubstrByWidth(row.getKey().toString(),width-20-font.width(number));
            graphics.drawString(font,name+number,x+8,y+114+(i-scroll)*12,0xFFF2E5B8);
        }
        if(rows.isEmpty())graphics.drawString(font,"No block data / 无方块数据",x+8,y+114,0xFFB8CBE0);
    }
    /**
     * Consumes scrolling inside the panel and adjusts the statistics list one row according to
     * the sign of the vertical movement. The right and bottom edges lie outside the panel.
     * @param mx cursor X in the host coordinate system
     * @param my cursor Y in the host coordinate system
     * @param horizontal horizontal scroll amount
     * @param vertical vertical scroll amount
     * @return true for a point inside this panel
     */
    @Override public boolean mouseScrolled(double mx,double my,double horizontal,double vertical) {
        if(mx<x||my<y||mx>=x+width||my>=y+height)return false;
        scroll=Math.max(0,scroll-(int)Math.signum(vertical));return true;
    }
    /**
     * Moves the panel and all existing buttons horizontally by the corresponding offset.
     * @param next new left coordinate in host pixels
     */
    @Override public void setX(int next) { int delta=next-x;x=next;for(var w:widgets)w.setX(w.getX()+delta); }
    /**
     * Moves the panel and all existing buttons vertically by the corresponding offset.
     * @param next new top coordinate in host pixels
     */
    @Override public void setY(int next) { int delta=next-y;y=next;for(var w:widgets)w.setY(w.getY()+delta); }
    /**
     * Reads the panel's horizontal origin.
     * @return left edge in logical host pixels
     */
    @Override public int getX(){return x;}
    /**
     * Reads the panel's vertical origin.
     * @return top edge in logical host pixels
     */
    @Override public int getY(){return y;}
    /**
     * Reads the width passed at construction.
     * @return panel width in logical pixels
     */
    @Override public int getWidth(){return width;}
    /**
     * Reads the height passed at construction.
     * @return panel height in logical pixels
     */
    @Override public int getHeight(){return height;}
    /**
     * Computes the panel's bounds from its current origin and fixed dimensions.
     * @return new rectangle in host GUI coordinates
     */
    @Override public net.minecraft.client.gui.navigation.ScreenRectangle getRectangle() {
        return new net.minecraft.client.gui.navigation.ScreenRectangle(x,y,width,height);
    }
    /**
     * Visits the controls in creation order.
     * @param consumer action applied to each existing panel button
     */
    @Override public void visitWidgets(Consumer<AbstractWidget> consumer){widgets.forEach(consumer);}
}
