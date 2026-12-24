package cn.kycraft.lattice.rendering.models.mc.backend.ui;

import cn.kycraft.lattice.rendering.models.mc.backend.GuiModelPreview;
import cn.kycraft.lattice.rendering.models.mc.scene.display.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Client viewer for a display root and a selected child model. A standalone viewer composites a
 * borrowed preview to the left of the layer panel; world mode overlays the same panel on the
 * already drawn world. The screen never pauses the game.
 */
public final class WorldDisplayScreen extends Screen {
    private final WorldDisplayTarget root;
    private final ModelDisplayTarget selected;
    private final GuiModelPreview preview;
    private final boolean ownsTarget,world;
    private final Runnable returnTo;
    private ModelDisplayPanel panel;
    private float panelScale=1;
    private int panelLeft;
    private long tick;
    private float yaw=-.55f,pitch=.25f,zoom=1,panX,panY;
    private int dragging=-1;
    private double dragDistance;
    private cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource.BlockHit hit;
    /**
     * Creates the viewer and, for standalone mode, a preview borrowing the root's model source.
     * The selected target supplies the panel; the root supplies the scene to inspect.
     * @param title title drawn above the viewer
     * @param root display supplying the preview or hosted world scene
     * @param selected model whose layers, animation and statistics the panel controls
     * @param world true to show controls over a world-hosted scene, false for an embedded GUI preview
     * @param ownsTarget true to close the root when this screen is removed
     * @param returnTo optional navigation action invoked by Back or Escape; null uses Minecraft's normal close
     */
    public WorldDisplayScreen(Component title,WorldDisplayTarget root,ModelDisplayTarget selected,boolean world,boolean ownsTarget,Runnable returnTo) {
        super(title);this.root=root;this.selected=selected;this.world=world;this.ownsTarget=ownsTarget;this.returnTo=returnTo;
        preview=world?null:new GuiModelPreview(root.borrowedSource());
    }
    /**
     * Returns the preview for the standalone viewer.
     * @return the borrowed preview associated with this screen, or null in world mode
     */
    public GuiModelPreview preview(){return preview;}
    /**
     * Returns the current responsive control panel. Initializing or resizing the screen creates a
     * new panel for the same selected target.
     * @return current panel, or null before screen initialization
     */
    public ModelDisplayPanel panel(){return panel;}
    /**
     * Converts a logical panel pixel to screen-space GUI coordinates using the current panel scale,
     * left inset and top margin. The returned vector is independent of later layout changes.
     * @param x horizontal position in unscaled panel pixels
     * @param y vertical position in unscaled panel pixels
     * @return new vector containing GUI-space X and Y
     */
    public org.joml.Vector2f panelScreenPosition(float x,float y){return new org.joml.Vector2f(panelLeft+x*panelScale,24+y*panelScale);}
    private int viewerWidth(){return Math.max(1,panelLeft-12);}
    /**
     * Lays out the right-hand control panel and Back button for the current GUI width and height.
     */
    @Override protected void init() {
        int reserved=Math.clamp((int)(width*.37),120,280);
        panelScale=Math.min(1,reserved/260f);panelLeft=width-reserved-8;
        panel=new ModelDisplayPanel(selected,260,Math.max(130,(int)((height-48)/panelScale)));
        addRenderableWidget(Button.builder(Component.literal("Back / 返回"),button->onClose()).bounds(width-98,height-22,90,20).build());
    }
    /**
     * Advances an unhosted standalone display by one logical 50 ms tick. A hosted display keeps
     * its own clock. A closed root triggers the configured close action.
     */
    @Override public void tick(){if(!world&&!root.isHosted())root.tick(++tick,.05);if(root.isClosed())onClose();}
    /**
     * Draws the standalone model when present, then the title, scaled panel, selection information
     * and screen widgets. World mode uses the already presented world as its background.
     * @param graphics Minecraft GUI drawing context
     * @param mx cursor X in GUI coordinates
     * @param my cursor Y in GUI coordinates
     * @param partial partial-tick interpolation for the model and panel
     */
    @Override public void render(GuiGraphics graphics,int mx,int my,float partial) {
        if(!world) {
            graphics.fill(0,0,width,height,0xFF121B27);
            preview.render(graphics,4,28,viewerWidth(),Math.max(1,height-40),partial);
            if(preview.failure()!=null)graphics.drawString(font,preview.failure(),8,30,0xFFFFA090);
        }
        graphics.drawString(font,title,8,8,0xFFE8F5FF);
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(panelLeft,24,0);graphics.pose().scale(panelScale,panelScale,1);
            panel.render(graphics,(int)((mx-panelLeft)/panelScale),(int)((my-24)/panelScale),partial);
        } finally { graphics.pose().popPose(); }
        if(hit!=null)ModelBlockInfo.draw(graphics,font,hit,8,38);
        super.render(graphics,mx,my,partial);
    }
    private boolean inViewer(double x,double y){return !world&&x>=4&&x<4+viewerWidth()&&y>=28&&y<height-12;}
    /**
     * Routes the click through the scaled panel and normal screen controls, then starts left-button
     * orbiting or middle-button panning if it is in the standalone preview.
     * @param x GUI X
     * @param y GUI Y
     * @param button Minecraft mouse button index
     * @return true when the panel, a screen widget or the preview accepts the click
     */
    @Override public boolean mouseClicked(double x,double y,int button) {
        if(panel.mouseClicked((x-panelLeft)/panelScale,(y-24)/panelScale,button)){setFocused(panel);return true;}
        if(super.mouseClicked(x,y,button))return true;
        if(inViewer(x,y)&&(button==0||button==2)){dragging=button;dragDistance=0;return true;}
        return false;
    }
    /**
     * Updates orbit or pan for the matching active preview drag; otherwise delegates to the screen.
     * @param x current GUI X
     * @param y current GUI Y
     * @param button mouse button being dragged
     * @param dx horizontal GUI displacement
     * @param dy vertical GUI displacement
     * @return true for a matching preview drag or when normal screen handling consumes the event
     */
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if(dragging==button) {
            dragDistance+=Math.hypot(dx,dy);
            if(button==0){yaw+=(float)dx*.01f;pitch=Math.clamp(pitch+(float)dy*.01f,-1.5f,1.5f);}
            else{panX+=(float)(dx/viewerWidth());panY+=(float)(dy/Math.max(1,height-40));}
            preview.setView(yaw,pitch,zoom,panX,panY);return true;
        }
        return super.mouseDragged(x,y,button,dx,dy);
    }
    /**
     * Forwards release to the panel and ends a matching preview drag. A left-button release in
     * the viewer after at most three GUI pixels of cumulative travel also picks the displayed block.
     * @param x GUI X at release
     * @param y GUI Y at release
     * @param button released mouse button
     * @return true for the active preview drag or when normal screen handling consumes the release
     */
    @Override public boolean mouseReleased(double x,double y,int button){
        panel.mouseReleased((x-panelLeft)/panelScale,(y-24)/panelScale,button);
        if(dragging==button){
            if(button==0&&dragDistance<=3&&inViewer(x,y))hit=preview.pick((x-4)/viewerWidth(),(y-28)/Math.max(1,height-40)).orElse(null);
            dragging=-1;return true;
        }
        return super.mouseReleased(x,y,button);
    }
    /**
     * Scrolls the panel first. A vertical wheel movement over the standalone preview changes its
     * zoom, bounded to 0.1–10; remaining wheel events go to normal screen handling.
     * @param x cursor GUI X
     * @param y cursor GUI Y
     * @param horizontal horizontal wheel movement
     * @param vertical vertical wheel movement
     * @return true when consumed by the panel, viewer or normal screen handling
     */
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(panel.mouseScrolled((x-panelLeft)/panelScale,(y-24)/panelScale,horizontal,vertical))return true;
        if(inViewer(x,y)){zoom=Math.clamp(zoom*(float)Math.exp(vertical*.1),.1f,10);preview.setView(yaw,pitch,zoom,panX,panY);return true;}
        return super.mouseScrolled(x,y,horizontal,vertical);
    }
    /**
     * Restores the default orbit, zoom and pan on R in standalone mode. Other keys retain normal
     * Minecraft screen handling.
     * @param key GLFW key code
     * @param scanCode platform scan code
     * @param modifiers GLFW modifier bits
     * @return true when the reset or normal screen handling accepts the key
     */
    @Override public boolean keyPressed(int key,int scanCode,int modifiers){
        if(!world&&key==org.lwjgl.glfw.GLFW.GLFW_KEY_R){yaw=-.55f;pitch=.25f;zoom=1;panX=panY=0;preview.setView(yaw,pitch,zoom,panX,panY);return true;}
        return super.keyPressed(key,scanCode,modifiers);
    }
    /**
     * Keeps the game running while the display is open.
     * @return false
     */
    @Override public boolean isPauseScreen(){return false;}
    /**
     * Leaves the underlying frame untouched. The standalone viewer paints its own backdrop in
     * {@link #render}; the world overlay keeps the rendered scene visible.
     * @param graphics GUI drawing context
     * @param x cursor GUI X
     * @param y cursor GUI Y
     * @param partial partial tick
     */
    @Override public void renderBackground(GuiGraphics graphics,int x,int y,float partial){}
    /**
     * Runs the supplied return action, or uses the normal Minecraft close behavior when none was set.
     */
    @Override public void onClose(){if(returnTo!=null)returnTo.run();else super.onClose();}
    /**
     * Closes the standalone preview, when present, and closes the root in a finally block when
     * this screen owns it. A borrowed root remains available to its owner.
     */
    @Override public void removed(){try{if(preview!=null)preview.close();}finally{if(ownsTarget)root.close();}}
}
