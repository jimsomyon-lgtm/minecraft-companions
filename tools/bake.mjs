import {readFileSync, writeFileSync} from 'node:fs'

const assets = 'src/main/resources/assets/companions/'
const axes = {
    north:[3,2,0,1], south:[6,7,5,4], east:[7,3,1,5],
    west:[2,6,4,0], up:[6,2,3,7], down:[0,4,5,1]
}
function rotate(point, pivot, angles) {
    const p = point.map((v,i) => v-pivot[i])
    angles.forEach((angle,i) => {
        const a=(i+1)%3, b=(i+2)%3
        const c=Math.cos(angle*Math.PI/180), s=Math.sin(angle*Math.PI/180)
        const x=p[a], y=p[b]
        p[a]=x*c-y*s
        p[b]=x*s+y*c
    })
    return p.map((v,i) => v+pivot[i])
}

function convert(kind) {
    const model=JSON.parse(readFileSync('models/'+kind+'.bbmodel'))
    const objects=new Map([...model.groups,...model.elements].map(e=>[e.uuid,e]))
    const bones=[]
    const {width,height}=model.resolution
    function walk(node,parent) {
        const item=objects.get(node.uuid||node)
        if(item.visibility===false || item.export===false) return
        if(node.children) {
            const bone={name:item.name,parent:parent?.name??'',origin:item.origin,
                rotation:item.rotation,faces:[],tracks:{}}
            bones.push(bone)
            for(const clip of model.animations) {
                const keys=clip.animators[item.uuid]?.keyframes
                if(!keys) continue
                const action=clip.name.split('.').at(-1)
                if(keys.some(k=>k.channel!==keys[0].channel || k.interpolation!=='linear'))
                    throw Error('Unexpected animation channels on '+item.name)
                bone.tracks[action]={channel:keys[0].channel,keys:keys.map(k=>{
                    const {x,y,z}=k.data_points[0]
                    return [k.time,+x,+y,+z]
                })}
            }
            for(const child of node.children) walk(child,bone)
            return
        }
        function face(points,uv) {
            const vertices=points.map((point,i)=>{
                const p=rotate(point,item.origin,item.rotation??[0,0,0])
                const [x,y,z]=p.map((v,j)=>v-parent.origin[j])
                return [-x,-y,z,uv[i][0]/width,uv[i][1]/height]
            })
            vertices.reverse()
            if(vertices.length===3) vertices.push(vertices[2])
            if(vertices.length!==4) throw Error(item.name)
            const polygon=vertices.flat()
            // Densely overlapping tail scales share a continuous cylindrical light direction.
            if(kind==='dragon' && parent.name.startsWith('Tail')){
                const center=parent.origin
                const next=objects.get(model.groups.find(g=>g.name==='Tail'+(+parent.name.slice(4)+1))?.uuid)
                const end=next?.origin??[9,5.2,9.3]
                const tangent=end.map((v,i)=>v-center[i])
                const p=[0,1,2].map(i=>points.reduce((sum,v)=>sum+v[i],0)/points.length-center[i])
                const t=p.reduce((sum,v,i)=>sum+v*tangent[i],0)/tangent.reduce((sum,v)=>sum+v*v,0)
                const normal=p.map((v,i)=>v-t*tangent[i])
                if(Math.hypot(...normal)>.01)polygon.push(-normal[0],-normal[1],normal[2])
            }
            parent.faces.push(polygon)
        }
        if(item.type==='mesh'){
            for(const f of Object.values(item.faces)){
                const keys=[...f.vertices].reverse()
                face(keys.map(k=>item.vertices[k].map((v,i)=>v+item.origin[i])),keys.map(k=>f.uv[k]))
            }
        }else{
            const corners=Array.from({length:8},(_,i)=>item.from.map((v,k)=>
                i&(1<<k)?item.to[k]+(item.inflate||0):v-(item.inflate||0)))
            for(const [direction,indices] of Object.entries(axes)){
                const f=item.faces[direction]
                if(f.texture==null)continue
                const [u,v,U,V]=f.uv
                const points=indices.map(i=>corners[i])
                for(let t=0;t<(f.rotation||0);t+=90)points.push(points.shift())
                face(points,[[u,v],[U,v],[U,V],[u,V]])
            }
        }
    }
    model.outliner.forEach(n=>walk(n,null))
    const lengths=Object.fromEntries(model.animations.map(a=>[a.name.split('.').at(-1),a.length]))
    const json=JSON.stringify({lengths,bones},(_,v)=>{
        if(typeof v!=='number')return v
        if(!Number.isFinite(v))throw Error('Invalid number')
        return +v.toFixed(7)
    })
    writeFileSync(assets+'models/'+kind+'.json',json)
    writeFileSync(assets+'textures/entity/'+kind+'.png',Buffer.from(model.textures[0].source.split(',')[1],'base64'))
    console.log(kind,bones.length,bones.reduce((n,b)=>n+b.faces.length,0))
}
convert('fish')
convert('dragon')
convert('mimi')

