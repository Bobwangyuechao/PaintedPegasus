const fs=require("fs"),rate=44100,n=rate*5,x=new Float64Array(n),pi=Math.PI
let seed=152
function rnd(){seed=(Math.imul(seed,1664525)+1013904223)>>>0;return seed/2147483648-1}
// Plucked string partials, subtle pitch slides and finger noise.
for (const [start,f,amp,slide] of [[.02,146.83,.52,0],[.61,220,.42,.025],[.98,293.66,.35,0],[1.43,440,.27,0],[2.12,329.63,.32,-.04],[2.72,293.66,.29,0],[3.34,246.94,.33,.04],[3.98,146.83,.48,0],[4.04,293.66,.23,0],[4.33,587.33,.14,0]]){
 let phase=0
 for(let i=Math.round(start*rate),j=0;i<n;i++,j++){
  const t=j/rate
  phase+=2*pi*f/rate*(1+.006*Math.exp(-35*t)+slide*Math.min(1,Math.max(0,(t-.18)*3))+.002*Math.sin(t*29))
  let y=0
  for(let k=1;k<=10;k++)y+=Math.sin(phase*k*(1+k*k*.000024))*Math.sin(.73*k)*Math.exp(-(1.35+.46*k)*t)/k
  x[i]+=amp*(y+.24*rnd()*Math.exp(-95*t))*Math.min(1,t*340)
 }
}
for(const [a,d,g] of [[.51,.62,.4],[1.18,.46,.19],[1.47,.47,.14],[2.02,.47,.15],[2.57,.46,.14],[3.12,.5,.15],[3.85,.21,.2],[4.41,.42,.15]]){
 let l=0,b=0
 for(let j=0;j<d*rate;j++){
 let t=j/rate,u=t/d
 l+=.32*(rnd()-l);b+=.09*(l-b)
 x[Math.round(a*rate)+j]+=g*(a<1?b:l-b)*Math.sin(pi*u)**1.5*(.64+.36*Math.sin(43*t))
 }
}
const w=Buffer.alloc(44+n*2)
w.write("RIFF");w.writeUInt32LE(w.length-8,4);w.write("WAVEfmt ",8);w.writeUInt32LE(16,16);w.writeUInt16LE(1,20);w.writeUInt16LE(1,22);w.writeUInt32LE(rate,24);w.writeUInt32LE(rate*2,28);w.writeUInt16LE(2,32);w.writeUInt16LE(16,34);w.write("data",36);w.writeUInt32LE(n*2,40)
for(let i=0;i<n;i++){if(i>5600)x[i]+=.15*x[i-5600]; w.writeInt16LE(Math.round(29500*Math.tanh(x[i]*1.55)*Math.min(1,(n-i)/16900)),44+i*2)}
fs.writeFileSync("app/src/main/res/raw/ink_opening.wav",w)
