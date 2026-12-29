"use client"

import { useEffect, useRef } from "react"

const scenes = [
  { name: "grid", beam: "#7dfff0", flare: "#fa36ad" },
  { name: "waves", beam: "#83edff", flare: "#536bff" },
  { name: "eclipse", beam: "#ffda93", flare: "#ff5542" },
  { name: "tunnel", beam: "#dbbaff", flare: "#9d4dff" },
]

let previous = -1

function nextScene() {
  try {
    const saved = sessionStorage.getItem("orion.hero")
    if (saved !== null) previous = scenes.findIndex(scene => scene.name === saved)
  } catch { /* Keep the in-memory selection when storage is blocked. */ }
  previous = previous < 0 ? Math.floor(Math.random() * scenes.length)
    : (previous + 1 + Math.floor(Math.random() * (scenes.length - 1))) % scenes.length
  const scene = scenes[previous]
  try { sessionStorage.setItem("orion.hero", scene.name) } catch { /* Private browsing */ }
  return scene
}

export function ArcadeField() {
  const ref = useRef<HTMLCanvasElement>(null)
  const selection = useRef<typeof scenes[number] | null>(null)

  useEffect(() => {
    const canvas = ref.current
    const hero = canvas?.parentElement
    const ctx = canvas?.getContext("2d")
    if (!canvas || !hero || !ctx) return

    const motion = matchMedia("(prefers-reduced-motion: reduce)")
    let scene = selection.current ?? nextScene()
    let frame = 0
    let visible = true
    let offset = 0
    let width = 0
    let height = 0

    const draw = (ms: number) => {
      if (!visible || !width || !height) return
      const time = motion.matches ? 0 : ms / 1000
      const x = width * (width < 680 ? .84 : .75) + (motion.matches ? 0 : offset)
      const y = height * .51
      const radius = Math.min(height * .43, width * .23)
      const { name, beam, flare } = scene
      ctx.clearRect(0, 0, width, height)
      const glow = ctx.createRadialGradient(x, y, 0, x, y, radius * 3)
      glow.addColorStop(0, flare + "68")
      glow.addColorStop(1, flare + "00")
      ctx.fillStyle = glow
      ctx.fillRect(0, 0, width, height)
      ctx.save()
      ctx.translate(x, y)

      if (name === "grid") {
        ctx.strokeStyle = flare + "66"
        ctx.beginPath()
        for (let i = -16; i <= 16; i++) {
          ctx.moveTo(i * 6, 0)
          ctx.lineTo(i * width * .1, height / 2)
        }
        for (let i = 0; i < 11; i++) {
          const depth = (i / 11 + time * .17) % 1
          const row = depth ** 2 * height / 2
          ctx.moveTo(-width, row)
          ctx.lineTo(width, row)
        }
        ctx.stroke()
        for (let i = 0; i < 8; i++) {
          const angle = time * (.2 + i * .04) + i * 1.7
          const size = radius * (.6 + i * .19)
          ctx.strokeStyle = i % 2 ? flare : beam
          ctx.beginPath()
          ctx.ellipse(0, 0, size, size * .42, -.2, angle, angle + 1.55)
          ctx.stroke()
        }
      } else if (name === "waves") {
        for (let i = 0; i < 26; i++) {
          ctx.strokeStyle = i % 5 ? flare + "aa" : beam
          ctx.beginPath()
          for (let u = -x; u <= width - x + 4; u += 4) {
            const phase = u / 92 + time * .65 + i * .1
            ctx.lineTo(u, Math.sin(phase) * radius * .57 + (i - 13) * 3)
          }
          ctx.stroke()
        }
      } else if (name === "eclipse") {
        ctx.shadowColor = flare
        ctx.shadowBlur = 26
        ctx.fillStyle = "#10091a"
        ctx.strokeStyle = beam
        ctx.lineWidth = 2
        ctx.beginPath()
        ctx.arc(0, 0, radius * .76, 0, Math.PI * 2)
        ctx.fill()
        ctx.stroke()
        ctx.rotate(-.24)
        for (let i = 0; i < 5; i++) {
          ctx.beginPath()
          ctx.ellipse(0, 0, radius * (1.55 + i * .12), radius * .19 + i * 3, 0, 0, Math.PI)
          ctx.strokeStyle = i === 0 ? beam : flare + "88"
          ctx.stroke()
        }
        ctx.fillStyle = beam
        ctx.beginPath()
        ctx.arc(Math.cos(time * .6) * radius * 1.55, Math.sin(time * .6) * radius * .19, 4, 0, Math.PI * 2)
        ctx.fill()
      } else {
        for (let i = 0; i < 16; i++) {
          const depth = (i / 16 + time * .09) % 1
          const size = radius * (.12 + depth ** 2 * 3)
          ctx.strokeStyle = i % 4 ? flare : beam
          ctx.globalAlpha = Math.sin(depth * Math.PI)
          ctx.beginPath()
          for (let side = 0; side < 6; side++) {
            const angle = side * Math.PI / 3 + depth + time * .12
            ctx.lineTo(Math.cos(angle) * size, Math.sin(angle) * size)
          }
          ctx.closePath()
          ctx.stroke()
        }
      }
      ctx.restore()
      if (!motion.matches) frame = requestAnimationFrame(draw)
    }

    const restart = () => {
      cancelAnimationFrame(frame)
      selection.current = scene
      hero.style.setProperty("--beam", scene.beam)
      hero.style.setProperty("--flare", scene.flare)
      width = canvas.clientWidth
      height = canvas.clientHeight
      const scale = Math.min(devicePixelRatio || 1, 2)
      canvas.width = width * scale
      canvas.height = height * scale
      ctx.setTransform(scale, 0, 0, scale, 0, 0)
      draw(performance.now())
    }
    const onShow = (event: PageTransitionEvent) => {
      if (event.persisted) {
        scene = nextScene()
        restart()
      }
    }
    const move = (event: PointerEvent) => {
      offset = (event.clientX - hero.getBoundingClientRect().left - width / 2) * .08
    }
    const resize = new ResizeObserver(restart)
    const visibility = new IntersectionObserver(([entry]) => {
      visible = entry.isIntersecting
      restart()
    })
    resize.observe(hero)
    visibility.observe(hero)
    motion.addEventListener("change", restart)
    window.addEventListener("pageshow", onShow)
    hero.addEventListener("pointermove", move)
    restart()
    return () => {
      cancelAnimationFrame(frame)
      resize.disconnect()
      visibility.disconnect()
      motion.removeEventListener("change", restart)
      window.removeEventListener("pageshow", onShow)
      hero.removeEventListener("pointermove", move)
    }
  }, [])

  return <canvas ref={ref} className="orion-arcade-field" aria-hidden="true" />
}
