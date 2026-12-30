package darcy.veterinary.presentation.print

import java.awt.*
import java.awt.font.FontRenderContext
import java.awt.font.GlyphVector
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.awt.image.BufferedImageOp
import java.awt.image.ImageObserver
import java.awt.image.RenderedImage
import java.awt.image.renderable.RenderableImage
import java.text.AttributedCharacterIterator

/** Draws as [target] does, and notes every string drawn, so tests can tell what was written. */
class RecordingGraphics(private val target: Graphics2D, private val strings: MutableList<String>) : Graphics2D() {
    override fun drawString(str: String, x: Int, y: Int) {
        strings += str
        target.drawString(str, x, y)
    }

    override fun drawString(str: String, x: Float, y: Float) {
        strings += str
        target.drawString(str, x, y)
    }

    override fun create(): Graphics = RecordingGraphics(target.create() as Graphics2D, strings)
    override fun dispose() = target.dispose()

    override fun drawString(iterator: AttributedCharacterIterator, x: Int, y: Int) = target.drawString(iterator, x, y)
    override fun drawString(iterator: AttributedCharacterIterator, x: Float, y: Float) = target.drawString(iterator, x, y)
    override fun drawGlyphVector(g: GlyphVector, x: Float, y: Float) = target.drawGlyphVector(g, x, y)
    override fun draw(s: Shape) = target.draw(s)
    override fun fill(s: Shape) = target.fill(s)
    override fun hit(rect: Rectangle, s: Shape, onStroke: Boolean) = target.hit(rect, s, onStroke)
    override fun drawImage(img: Image, xform: AffineTransform, obs: ImageObserver?) = target.drawImage(img, xform, obs)
    override fun drawImage(img: BufferedImage, op: BufferedImageOp?, x: Int, y: Int) = target.drawImage(img, op, x, y)
    override fun drawRenderedImage(img: RenderedImage, xform: AffineTransform) = target.drawRenderedImage(img, xform)
    override fun drawRenderableImage(img: RenderableImage, xform: AffineTransform) = target.drawRenderableImage(img, xform)
    override fun getDeviceConfiguration(): GraphicsConfiguration = target.deviceConfiguration
    override fun setComposite(comp: Composite) { target.composite = comp }
    override fun getComposite(): Composite = target.composite
    override fun setPaint(paint: Paint?) { target.paint = paint }
    override fun getPaint(): Paint = target.paint
    override fun setStroke(s: Stroke) { target.stroke = s }
    override fun getStroke(): Stroke = target.stroke
    override fun setRenderingHint(hintKey: RenderingHints.Key, hintValue: Any) = target.setRenderingHint(hintKey, hintValue)
    override fun getRenderingHint(hintKey: RenderingHints.Key): Any? = target.getRenderingHint(hintKey)
    override fun setRenderingHints(hints: Map<*, *>) = target.setRenderingHints(hints)
    override fun addRenderingHints(hints: Map<*, *>) = target.addRenderingHints(hints)
    override fun getRenderingHints(): RenderingHints = target.renderingHints
    override fun translate(x: Int, y: Int) = target.translate(x, y)
    override fun translate(tx: Double, ty: Double) = target.translate(tx, ty)
    override fun rotate(theta: Double) = target.rotate(theta)
    override fun rotate(theta: Double, x: Double, y: Double) = target.rotate(theta, x, y)
    override fun scale(sx: Double, sy: Double) = target.scale(sx, sy)
    override fun shear(shx: Double, shy: Double) = target.shear(shx, shy)
    override fun transform(Tx: AffineTransform) = target.transform(Tx)
    override fun setTransform(Tx: AffineTransform) { target.transform = Tx }
    override fun getTransform(): AffineTransform = target.transform
    override fun setBackground(color: Color) { target.background = color }
    override fun getBackground(): Color = target.background
    override fun clip(s: Shape) = target.clip(s)
    override fun getFontRenderContext(): FontRenderContext = target.fontRenderContext
    override fun getColor(): Color = target.color
    override fun setColor(c: Color?) { target.color = c }
    override fun setPaintMode() = target.setPaintMode()
    override fun setXORMode(c1: Color) = target.setXORMode(c1)
    override fun getFont(): Font = target.font
    override fun setFont(font: Font?) { target.font = font }
    override fun getFontMetrics(f: Font): FontMetrics = target.getFontMetrics(f)
    override fun getClipBounds(): Rectangle? = target.clipBounds
    override fun clipRect(x: Int, y: Int, width: Int, height: Int) = target.clipRect(x, y, width, height)
    override fun setClip(x: Int, y: Int, width: Int, height: Int) = target.setClip(x, y, width, height)
    override fun getClip(): Shape? = target.clip
    override fun setClip(clip: Shape?) { target.clip = clip }
    override fun copyArea(x: Int, y: Int, width: Int, height: Int, dx: Int, dy: Int) =
        target.copyArea(x, y, width, height, dx, dy)
    override fun drawLine(x1: Int, y1: Int, x2: Int, y2: Int) = target.drawLine(x1, y1, x2, y2)
    override fun fillRect(x: Int, y: Int, width: Int, height: Int) = target.fillRect(x, y, width, height)
    override fun clearRect(x: Int, y: Int, width: Int, height: Int) = target.clearRect(x, y, width, height)
    override fun drawRoundRect(x: Int, y: Int, width: Int, height: Int, arcWidth: Int, arcHeight: Int) =
        target.drawRoundRect(x, y, width, height, arcWidth, arcHeight)
    override fun fillRoundRect(x: Int, y: Int, width: Int, height: Int, arcWidth: Int, arcHeight: Int) =
        target.fillRoundRect(x, y, width, height, arcWidth, arcHeight)
    override fun drawOval(x: Int, y: Int, width: Int, height: Int) = target.drawOval(x, y, width, height)
    override fun fillOval(x: Int, y: Int, width: Int, height: Int) = target.fillOval(x, y, width, height)
    override fun drawArc(x: Int, y: Int, width: Int, height: Int, startAngle: Int, arcAngle: Int) =
        target.drawArc(x, y, width, height, startAngle, arcAngle)
    override fun fillArc(x: Int, y: Int, width: Int, height: Int, startAngle: Int, arcAngle: Int) =
        target.fillArc(x, y, width, height, startAngle, arcAngle)
    override fun drawPolyline(xPoints: IntArray, yPoints: IntArray, nPoints: Int) =
        target.drawPolyline(xPoints, yPoints, nPoints)
    override fun drawPolygon(xPoints: IntArray, yPoints: IntArray, nPoints: Int) =
        target.drawPolygon(xPoints, yPoints, nPoints)
    override fun fillPolygon(xPoints: IntArray, yPoints: IntArray, nPoints: Int) =
        target.fillPolygon(xPoints, yPoints, nPoints)
    override fun drawImage(img: Image, x: Int, y: Int, observer: ImageObserver?) = target.drawImage(img, x, y, observer)
    override fun drawImage(img: Image, x: Int, y: Int, width: Int, height: Int, observer: ImageObserver?) =
        target.drawImage(img, x, y, width, height, observer)
    override fun drawImage(img: Image, x: Int, y: Int, bgcolor: Color?, observer: ImageObserver?) =
        target.drawImage(img, x, y, bgcolor, observer)
    override fun drawImage(img: Image, x: Int, y: Int, width: Int, height: Int, bgcolor: Color?, observer: ImageObserver?) =
        target.drawImage(img, x, y, width, height, bgcolor, observer)
    override fun drawImage(
        img: Image, dx1: Int, dy1: Int, dx2: Int, dy2: Int, sx1: Int, sy1: Int, sx2: Int, sy2: Int, observer: ImageObserver?
    ) = target.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, observer)
    override fun drawImage(
        img: Image, dx1: Int, dy1: Int, dx2: Int, dy2: Int, sx1: Int, sy1: Int, sx2: Int, sy2: Int,
        bgcolor: Color?, observer: ImageObserver?
    ) = target.drawImage(img, dx1, dy1, dx2, dy2, sx1, sy1, sx2, sy2, bgcolor, observer)
}
