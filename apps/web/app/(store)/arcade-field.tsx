"use client"

import { useEffect, useRef } from "react"

export function ArcadeField() {
  const ref = useRef<HTMLCanvasElement>(null)

  useEffect(() => {
    const field = ref.current
    const hero = field?.parentElement
    const ctx = field?.getContext("2d")
    if (!field || !hero || !ctx) return

    const motion = matchMedia('(prefers-reduced-motion: reduce)');
    let width = 0, height = 0, frame = 0;
    let pointer: number | null = null;
    const onPointerMove = (event: PointerEvent) => {
      const bounds = hero.getBoundingClientRect();
      pointer = (event.clientX - bounds.left) / bounds.width;
    };
    const onPointerLeave = () => { pointer = null; };
    hero.addEventListener('pointermove', onPointerMove);
    hero.addEventListener('pointerleave', onPointerLeave);
    const size = () => {
      width = field.clientWidth;
      height = field.clientHeight;
      const scale = Math.min(devicePixelRatio || 1, 2);
      field.width = width * scale;
      field.height = height * scale;
      ctx.setTransform(scale,0,0,scale,0,0);
    }
    const paint = (ms: number) => {
      ctx.clearRect(0,0,width,height);
      const t = motion.matches ? 0 : ms / 1000;
      const right = width * (width < 680 ? .84 : .76);
      const x = right + (motion.matches ? 0 : ((pointer ?? .5) - .5) * width * .1);
      const horizon = height * .55;
      const radius = Math.min(width*.31,height*.55);
      const glow = ctx.createRadialGradient(x,horizon,0,x,horizon,radius*1.5);
      glow.addColorStop(0,'#8540f766');
      glow.addColorStop(.48,'#dc319033');
      glow.addColorStop(1,'#07071100');
      ctx.fillStyle=glow;
      ctx.fillRect(0,0,width,height);
      ctx.save();
      ctx.beginPath();ctx.rect(0,horizon,width,height-horizon);ctx.clip();
      ctx.strokeStyle='#e84cf05c';
      for(let i=-19;i<=19;i++){
        ctx.beginPath();ctx.moveTo(x+i*5,horizon);ctx.lineTo(x+i*width*.16,height);ctx.stroke();
      }
      for(let i=0;i<14;i++){
        const d=(i/14+t*.17)%1;
        const y=horizon+d*d*(height-horizon);
        ctx.beginPath();ctx.moveTo(0,y);ctx.lineTo(width,y);ctx.stroke();
      }
      ctx.restore();
      for(let i=0;i<9;i++){
        const a=t*(.18+i*.025)+i*1.7;
        const r=radius*(.4+i*.067);
        ctx.save();ctx.translate(x,horizon);ctx.rotate(-.28+i*.072);
        ctx.lineWidth=i%3===0?2:1;
        ctx.strokeStyle=i%2?'#fc4ac6':'#55f6f1';
        ctx.shadowColor=ctx.strokeStyle;ctx.shadowBlur=10;
        ctx.beginPath();ctx.ellipse(0,0,r,r*.57,0,a,a+1.3);ctx.stroke();
        ctx.restore();
      }
      for(let i=0;i<58;i++){
        const a=i*2.39996+t*.12;
        const r=radius*(.14+((i*37)%61)/60);
        ctx.fillStyle=i%3?'#ff74cd99':'#88fff3';
        ctx.fillRect(x+Math.cos(a)*r,horizon+Math.sin(a)*r*.72,i%7===0?3:1.5,1.5);
      }
      if(!motion.matches) frame=requestAnimationFrame(paint);
    }
    const restart = () => {
      cancelAnimationFrame(frame);
      size();
      paint(performance.now());
    }
    const observer = new ResizeObserver(restart);
    observer.observe(hero);
    motion.addEventListener('change',restart);
    restart();
    return () => {
      cancelAnimationFrame(frame)
      observer.disconnect()
      motion.removeEventListener('change', restart)
      hero.removeEventListener('pointermove', onPointerMove)
      hero.removeEventListener('pointerleave', onPointerLeave)
    }
  }, [])

  return <canvas ref={ref} className="orion-arcade-field" aria-hidden="true" />
}
