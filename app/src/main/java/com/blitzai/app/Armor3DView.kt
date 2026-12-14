package com.blitzai.app

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLU
import android.opengl.Matrix
import android.view.MotionEvent
import kotlin.math.max
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Interactive schematic 3D tank. This is deliberately labelled schematic:
 * it is not a game-extracted model or a source of real tank armor geometry.
 */
class Armor3DView(context: Context) : GLSurfaceView(context) {
    private val tankRenderer = TankRenderer()
    private var previousX = 0f
    private var previousY = 0f

    init {
        setEGLContextClientVersion(2)
        setRenderer(tankRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        isFocusable = true
    }

    fun setSelectedPlate(plate: String) {
        tankRenderer.selectedPlate = plate
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                previousX = event.x
                previousY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - previousX
                val dy = event.y - previousY
                tankRenderer.rotationY += dx * 0.55f
                tankRenderer.rotationX = (tankRenderer.rotationX + dy * 0.45f).coerceIn(-35f, 35f)
                previousX = event.x
                previousY = event.y
                return true
            }
        }
        return true
    }

    private class TankRenderer : GLSurfaceView.Renderer {
        @Volatile var rotationY = -28f
        @Volatile var rotationX = 18f
        @Volatile var selectedPlate = "Лоб корпуса"
        private var program = 0
        private var positionHandle = 0
        private var colorHandle = 0
        private var mvpHandle = 0
        private val projection = FloatArray(16)
        private val view = FloatArray(16)
        private val model = FloatArray(16)
        private val mvp = FloatArray(16)
        private val vertices: FloatBuffer = ByteBuffer.allocateDirect(CUBE.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(CUBE); position(0) }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0.035f, 0.055f, 0.045f, 1f)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            val vertexShader = compile(GLES20.GL_VERTEX_SHADER, """
                uniform mat4 uMvp;
                attribute vec3 aPosition;
                void main() { gl_Position = uMvp * vec4(aPosition, 1.0); }
            """.trimIndent())
            val fragmentShader = compile(GLES20.GL_FRAGMENT_SHADER, """
                precision mediump float;
                uniform vec4 uColor;
                void main() { gl_FragColor = uColor; }
            """.trimIndent())
            program = GLES20.glCreateProgram().also {
                GLES20.glAttachShader(it, vertexShader)
                GLES20.glAttachShader(it, fragmentShader)
                GLES20.glLinkProgram(it)
            }
            positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
            colorHandle = GLES20.glGetUniformLocation(program, "uColor")
            mvpHandle = GLES20.glGetUniformLocation(program, "uMvp")
            Matrix.setLookAtM(view, 0, 4.2f, 3.0f, 5.4f, 0f, 0.2f, 0f, 0f, 1f, 0f)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, max(1, height))
            Matrix.perspectiveM(projection, 0, 38f, width.toFloat() / max(1, height), 0.1f, 40f)
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            GLES20.glUseProgram(program)
            val rotation = FloatArray(16)
            val vp = FloatArray(16)
            Matrix.setRotateEulerM(rotation, 0, rotationX, rotationY, 0f)
            Matrix.multiplyMM(vp, 0, projection, 0, view, 0)
            val scene = FloatArray(16)
            Matrix.multiplyMM(scene, 0, vp, 0, rotation, 0)

            // Tracks and road wheels.
            box(scene, -0.02f, -0.38f, 0f, 2.45f, 0.32f, 2.05f, 0.16f, 0.19f, 0.17f)
            box(scene, -0.02f, -0.38f, 0.0f, 2.25f, 0.22f, 1.85f, 0.28f, 0.32f, 0.28f)

            // Hull.
            box(scene, 0f, 0f, 0f, 2.0f, 0.62f, 1.55f, 0.31f, 0.39f, 0.32f)

            // Armor faces are separate thin plates, so the selected face can glow.
            plate(scene, "Лоб корпуса", 0f, 0.03f, 0.80f, 1.78f, 0.50f, 0.045f)
            plate(scene, "Корма", 0f, 0.03f, -0.80f, 1.78f, 0.50f, 0.045f)
            plate(scene, "Борт", 1.02f, 0.03f, 0f, 0.045f, 0.50f, 1.42f)
            plate(scene, "Борт", -1.02f, 0.03f, 0f, 0.045f, 0.50f, 1.42f)
            plate(scene, "Крыша", 0f, 0.34f, 0f, 1.78f, 0.045f, 1.42f)

            // Turret and gun.
            box(scene, 0f, 0.55f, -0.02f, 1.15f, 0.48f, 1.05f, 0.39f, 0.48f, 0.38f)
            plate(scene, "Башня", 0f, 0.57f, 0.53f, 1.05f, 0.38f, 0.05f)
            box(scene, 0f, 0.58f, 0.95f, 0.16f, 0.16f, 1.05f, 0.42f, 0.43f, 0.40f)
            box(scene, 0f, 0.58f, 1.60f, 0.09f, 0.09f, 0.45f, 0.52f, 0.53f, 0.50f)
        }

        private fun plate(
            scene: FloatArray, name: String, x: Float, y: Float, z: Float,
            sx: Float, sy: Float, sz: Float
        ) {
            val selected = selectedPlate == name
            val color = if (selected) floatArrayOf(0.72f, 0.91f, 0.25f, 1f)
                else floatArrayOf(0.47f, 0.56f, 0.48f, 1f)
            box(scene, x, y, z, sx, sy, sz, color[0], color[1], color[2])
        }

        private fun box(
            scene: FloatArray, x: Float, y: Float, z: Float,
            sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float
        ) {
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, x, y, z)
            Matrix.scaleM(model, 0, sx, sy, sz)
            Matrix.multiplyMM(mvp, 0, scene, 0, model, 0)
            GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0)
            GLES20.glUniform4f(colorHandle, r, g, b, 1f)
            vertices.position(0)
            GLES20.glEnableVertexAttribArray(positionHandle)
            GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, vertices)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36)
            GLES20.glDisableVertexAttribArray(positionHandle)
        }

        private fun compile(type: Int, source: String): Int =
            GLES20.glCreateShader(type).also {
                GLES20.glShaderSource(it, source)
                GLES20.glCompileShader(it)
            }
    }

    companion object {
        // Unit cube: 6 faces, two triangles per face.
        private val CUBE = floatArrayOf(
            -0.5f,-0.5f, 0.5f,  0.5f,-0.5f, 0.5f,  0.5f,0.5f,0.5f,
            -0.5f,-0.5f, 0.5f,  0.5f,0.5f,0.5f, -0.5f,0.5f,0.5f,
             0.5f,-0.5f,-0.5f, -0.5f,-0.5f,-0.5f, -0.5f,0.5f,-0.5f,
             0.5f,-0.5f,-0.5f, -0.5f,0.5f,-0.5f,  0.5f,0.5f,-0.5f,
            -0.5f,-0.5f,-0.5f, -0.5f,-0.5f,0.5f, -0.5f,0.5f,0.5f,
            -0.5f,-0.5f,-0.5f, -0.5f,0.5f,0.5f, -0.5f,0.5f,-0.5f,
             0.5f,-0.5f,0.5f, 0.5f,-0.5f,-0.5f, 0.5f,0.5f,-0.5f,
             0.5f,-0.5f,0.5f, 0.5f,0.5f,-0.5f, 0.5f,0.5f,0.5f,
            -0.5f,0.5f,0.5f, 0.5f,0.5f,0.5f, 0.5f,0.5f,-0.5f,
            -0.5f,0.5f,0.5f, 0.5f,0.5f,-0.5f, -0.5f,0.5f,-0.5f,
            -0.5f,-0.5f,-0.5f, 0.5f,-0.5f,-0.5f, 0.5f,-0.5f,0.5f,
            -0.5f,-0.5f,-0.5f, 0.5f,-0.5f,0.5f, -0.5f,-0.5f,0.5f
        )
    }
}
