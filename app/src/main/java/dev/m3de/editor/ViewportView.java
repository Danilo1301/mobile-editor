package dev.m3de.editor;

import android.annotation.SuppressLint;
import android.content.Context;
import android.opengl.GLSurfaceView;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

/**
 * Área 3D. Um dedo gira a câmera (ou aplica a ferramenta ativa), dois dedos arrastam e
 * dão zoom, um toque curto seleciona.
 */
public final class ViewportView extends GLSurfaceView {
    interface Listener {
        /** Devolve true se o arrasto de um dedo pertence à ferramenta, e não à câmera. */
        boolean onDragStart(float x, float y);
        void onDrag(float x0, float y0, float x, float y);
        void onDragEnd(boolean commit);
        void onTap(float x, float y);
        void onOrbit(float dx, float dy);
        void onPanZoom(float dx, float dy, float factor);
        void onResized();
    }

    final SceneRenderer renderer = new SceneRenderer();
    private final float slop;
    private Listener listener;
    private float downX, downY, lastX, lastY, lastSpan;
    private boolean moved, multiTouch, toolDrag;

    public ViewportView(Context context, AttributeSet attributes) {
        super(context, attributes);
        setEGLContextClientVersion(2);
        setRenderer(renderer);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    void setListener(Listener l) {
        listener = l;
    }

    void show(RenderState state) {
        renderer.setState(state);
        requestRender();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (listener != null) post(listener::onResized);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (listener == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = e.getX();
                downY = lastY = e.getY();
                moved = multiTouch = toolDrag = false;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (toolDrag) listener.onDragEnd(false);
                toolDrag = false;
                multiTouch = true;
                rememberFingers(e, -1);
                break;
            case MotionEvent.ACTION_POINTER_UP:
                rememberFingers(e, e.getActionIndex());
                break;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() >= 2) {
                    float x = (e.getX(0) + e.getX(1)) / 2, y = (e.getY(0) + e.getY(1)) / 2;
                    float span = span(e);
                    if (lastSpan > 0 && span > 0) listener.onPanZoom(x - lastX, y - lastY, span / lastSpan);
                    lastX = x;
                    lastY = y;
                    lastSpan = span;
                } else if (!multiTouch) {
                    if (!moved && Math.hypot(e.getX() - downX, e.getY() - downY) > slop) {
                        moved = true;
                        toolDrag = listener.onDragStart(downX, downY);
                    }
                    if (moved) {
                        if (toolDrag) listener.onDrag(downX, downY, e.getX(), e.getY());
                        else listener.onOrbit(e.getX() - lastX, e.getY() - lastY);
                    }
                    lastX = e.getX();
                    lastY = e.getY();
                }
                break;
            case MotionEvent.ACTION_UP:
                if (toolDrag) listener.onDragEnd(true);
                else if (!moved && !multiTouch) listener.onTap(e.getX(), e.getY());
                toolDrag = false;
                break;
            case MotionEvent.ACTION_CANCEL:
                if (toolDrag) listener.onDragEnd(false);
                toolDrag = false;
                break;
            default:
                break;
        }
        return true;
    }

    private void rememberFingers(MotionEvent e, int leaving) {
        lastSpan = 0;
        if (e.getPointerCount() < 2 || leaving >= 0 && e.getPointerCount() < 3) return;
        lastX = (e.getX(0) + e.getX(1)) / 2;
        lastY = (e.getY(0) + e.getY(1)) / 2;
        lastSpan = span(e);
    }

    private static float span(MotionEvent e) {
        return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
    }
}
