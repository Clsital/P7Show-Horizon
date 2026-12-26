// 3D scenery module for P7Show v2.3.1 · Twilight Edition
// Preserves 100% of v2.3.1 native features (SR, Minimap, Weather, TPMS, Customizer, GPS sky heading).
const SKIES = {
  night: {
    sky: [[0,'#02050d'],[.58,'#040c1e'],[.76,'#091834'],[.88,'#152d52'],[.96,'#2d4a70'],[1,'#4d6b8e']],
    glow: [[.74,'#ffcf9a',.34,.36,.13],[.30,'#6d8fc0',.20,.38,.18]],
    haze: '#5c789e', hazeA: .30, line: .20,
    cloud: { cover:.28, alpha:.24, lit:'#2b4570', shade:'#071024', stretch:2.4, size:1.1, seed:41 },
    ridge: '#16233b',
    ground: { far:'#283a56', mid:'#0f1a2d', near:'#04070f', sheen:'#9ab4d6', sheenA:.18, tex:.14, glint:0, sunDir:[.65,.18,-.74] },
    pool: ['#8eb0dd',.07], stars: true, grain: .028
  },
  morning: {
    sky: [[0,'#3b68a3'],[.56,'#4d78ad'],[.74,'#7fa2cc'],[.86,'#bcc8de'],[.94,'#eccdb8'],[1,'#ffe4c4']],
    glow: [[.30,'#fff1d4',.80,.36,.16],[.30,'#ffd2a4',.48,.18,.08]],
    haze: '#fae0c6', hazeA: .46, line: .28,
    cloud: { cover:.42, alpha:.78, lit:'#fff4e6', shade:'#8f97b5', stretch:1.9, size:1.0, seed:7 },
    ridge: '#a59aa6',
    ground: { far:'#ccb8b0', mid:'#6e6972', near:'#2d2c35', sheen:'#ffe1c0', sheenA:.24, tex:.13, glint:.14, sunDir:[-.65,.22,-.72] },
    pool: ['#fff0dc',.05], grain: .022
  },
  daylight: {
    sky: [[0,'#134e9c'],[.56,'#1f62b4'],[.74,'#3f86d2'],[.86,'#7eb6e6'],[.95,'#c7e2f4'],[1,'#eef6fa']],
    glow: [[.62,'#ffffff',.40,.42,.15],[.15,'#ffffff',.25,.35,.22]],
    haze: '#eaf3f9', hazeA: .45, line: .22,
    cloud: { cover:.44, alpha:.95, lit:'#ffffff', shade:'#96aec9', stretch:1.5, size:.95, seed:3 },
    ridge: '#a4b2c0',
    ground: { far:'#c7d3dc', mid:'#6c757e', near:'#2e343c', sheen:'#e8f3fb', sheenA:.22, tex:.13, glint:0, sunDir:[.4,.55,-.72] },
    pool: ['#ffffff',.045], grain: .02
  },
  twilight: {
    sky: [[0,'#111433'],[.58,'#1b1d45'],[.74,'#423b70'],[.85,'#8e5984'],[.94,'#e8886e'],[1,'#ffc685']],
    glow: [[.78,'#ffd79a',.82,.38,.15],[.78,'#ff9a6a',.48,.20,.08]],
    haze: '#f3b78b', hazeA: .42, line: .32,
    cloud: { cover:.48, alpha:.86, lit:'#ffb487', shade:'#3b2e54', stretch:2.6, size:1.0, seed:23 },
    ridge: '#4a3546',
    ground: { far:'#9b6e6d', mid:'#3e2e3d', near:'#141019', sheen:'#ffbd8a', sheenA:.26, tex:.13, glint:.18, sunDir:[.74,.16,-.65] },
    pool: ['#ffcfa6',.05], grain: .025
  }
};

const hex = c => [parseInt(c.substr(1,2),16),parseInt(c.substr(3,2),16),parseInt(c.substr(5,2),16)];
const clamp01 = v => v < 0 ? 0 : v > 1 ? 1 : v;
const smooth = (a,b,v) => { const t = clamp01((v-a)/(b-a)); return t*t*(3-2*t); };

function makeNoise(seed) {
  const hash = (x,y) => {
    let h = (Math.imul(x,374761393) + Math.imul(y,668265263) + Math.imul(seed,1442695041)) | 0;
    h = Math.imul(h ^ (h >>> 13), 1274126177); h ^= h >>> 16;
    return (h >>> 0) / 4294967296;
  };
  const noise = (x,y) => {
    const ix = Math.floor(x), iy = Math.floor(y), fx = x-ix, fy = y-iy;
    const ux = fx*fx*(3-2*fx), uy = fy*fy*(3-2*fy);
    const a = hash(ix,iy), b = hash(ix+1,iy), c = hash(ix,iy+1), d = hash(ix+1,iy+1);
    return a + (b-a)*ux + (c-a)*uy + (a-b-c+d)*ux*uy;
  };
  noise.fbm = (x,y,oct,lod) => {
    let sum = 0, amp = .5, f = 1, norm = 0;
    for (let o = 0; o < oct; o++) {
      const wgt = lod ? clamp01(1/(f*lod)/1.5 - .5) : 1;
      sum += amp * (wgt * noise(x*f + o*17.13, y*f - o*9.71) + (1-wgt) * .5);
      norm += amp; amp *= .5; f *= 2.03;
    }
    return sum / norm;
  };
  return noise;
}

let grainTile = null;
function getGrain() {
  if (grainTile) return grainTile;
  grainTile = document.createElement('canvas');
  grainTile.width = grainTile.height = 256;
  const c = grainTile.getContext('2d'), im = c.createImageData(256,256);
  let s = 99991;
  for (let i = 0; i < im.data.length; i += 4) {
    s = s * 16807 % 2147483647;
    const v = 128 + ((s / 2147483647) - .5) * 190;
    im.data[i] = im.data[i+1] = im.data[i+2] = v; im.data[i+3] = 255;
  }
  c.putImageData(im,0,0);
  return grainTile;
}

const skyTexCache = {};
function buildSkyTexture(key) {
  if (skyTexCache[key]) return skyTexCache[key];
  const cfg = SKIES[key] || SKIES.night;
  const w = 2048, h = 1024, y = 512;
  const cv = document.createElement('canvas');
  cv.width = w; cv.height = h;
  const g = cv.getContext('2d');
  let seed = 737;
  const rand = () => (seed = seed * 16807 % 2147483647) / 2147483647;
  const noise = makeNoise(cfg.cloud.seed);

  let grad = g.createLinearGradient(0, 0, 0, y);
  cfg.sky.forEach(([p, c]) => grad.addColorStop(p, c));
  g.fillStyle = grad; g.fillRect(0, 0, w, y);

  grad = g.createLinearGradient(0, y, 0, h);
  grad.addColorStop(0, cfg.ground.far);
  grad.addColorStop(.18, cfg.ground.mid);
  grad.addColorStop(1, cfg.ground.near);
  g.fillStyle = grad; g.fillRect(0, y, w, h - y);

  function glowWrap(gx, c, a, rx, ry) {
    for (const off of [-w, 0, w]) {
      g.save();
      g.translate(gx * w + off, y);
      g.scale(w * rx, y * ry * 2.0);
      const light = g.createRadialGradient(0, 0, 0, 0, 0, 1);
      light.addColorStop(0, c); light.addColorStop(.38, c + '88'); light.addColorStop(1, c + '00');
      g.globalAlpha = a; g.fillStyle = light; g.fillRect(-1, -1, 2, 2);
      g.restore();
    }
  }
  for (const [gx, c, a, rx, ry] of cfg.glow) glowWrap(gx, c, a, rx, ry);

  if (cfg.stars) {
    const star = (x, z, r, a) => {
      g.globalAlpha = a; g.fillStyle = '#eef6ff';
      g.beginPath(); g.arc(x, z, r, 0, Math.PI * 2); g.fill();
    };
    for (let i = 0; i < 1400; i++) {
      const x = rand() * w, z = y * (.50 + rand() * .47), fade = 1 - smooth(.82, .97, z / y);
      const r = (.32 + rand() ** 6 * 1.15);
      star(x, z, r, (.22 + rand() * .75) * fade);
      if (r > 0.95) {
        g.save(); g.translate(x, z);
        const lg = g.createRadialGradient(0, 0, 0, 0, 0, r * 3.8);
        lg.addColorStop(0, '#b9dcff'); lg.addColorStop(1, '#b9dcff00');
        g.globalAlpha = .25 * fade; g.fillStyle = lg;
        g.beginPath(); g.arc(0, 0, r * 3.8, 0, Math.PI * 2); g.fill();
        g.restore();
      }
    }
    for (let i = 0; i < 1200; i++) {
      const t = rand(), off = (rand() + rand() + rand() - 1.5) * y * .06;
      const x = t * w, z = y * (.72 + .12 * Math.sin(t * Math.PI * 2)) + off;
      if (z > 0 && z < y) star(x, z, .28 + rand() * .32, (.14 + rand() * .30) * (1 - smooth(.84, .96, z / y)));
    }
    g.globalAlpha = 1;
  }

  const cc = cfg.cloud, cw = 1024, ch = 256;
  const cloud = document.createElement('canvas'); cloud.width = cw; cloud.height = ch;
  const cctx = cloud.getContext('2d'), cim = cctx.createImageData(cw, ch), cd = cim.data;
  const lit = hex(cc.lit), shade = hex(cc.shade);
  const lo = .58 - cc.cover * .25;
  for (let j = 0; j < ch; j++) {
    const v = (j + .5) / ch;
    const elev = Math.max(.02, Math.cos(v * Math.PI * .5));
    const horizonFade = 1 - smooth(.84, .995, v) * .95;
    const rad = Math.sin(v * Math.PI * .5) / (elev + .12);
    const lod = (.008 + rad * .006) / cc.size;
    for (let i = 0; i < cw; i++) {
      const ang = ((i + .5) / cw) * Math.PI * 2;
      const px = Math.cos(ang) * rad * 0.85 / cc.size / cc.stretch;
      const pz = Math.sin(ang) * rad * 0.85 / cc.size;
      const warp = noise.fbm(px * .65 + 4.1, pz * .65 - 2.3, 3, lod * .6) - .5;
      const n = noise.fbm(px + warp * .85, pz + warp * .55, 5, lod);
      const dens = smooth(lo, lo + .13, n);
      const o = (j * cw + i) * 4;
      if (dens <= 0) { cd[o + 3] = 0; continue; }
      const n2 = noise.fbm(px + warp * .85 + .07, pz + warp * .55 - .07, 4, lod);
      const s = clamp01(.44 + (n2 - n) * 6.5 + dens * .24);
      cd[o] = lit[0] + (shade[0] - lit[0]) * s;
      cd[o + 1] = lit[1] + (shade[1] - lit[1]) * s;
      cd[o + 2] = lit[2] + (shade[2] - lit[2]) * s;
      cd[o + 3] = 255 * dens * cc.alpha * horizonFade;
    }
  }
  cctx.putImageData(cim, 0, 0);
  g.imageSmoothingEnabled = true; g.imageSmoothingQuality = 'high';
  g.drawImage(cloud, 0, 0, w, y);

  grad = g.createLinearGradient(0, y - 44, 0, y + 4);
  grad.addColorStop(0, cfg.haze + '00');
  grad.addColorStop(.72, cfg.haze + Math.round(cfg.hazeA * 125).toString(16).padStart(2, '0'));
  grad.addColorStop(1, cfg.haze + Math.round(cfg.hazeA * 255).toString(16).padStart(2, '0'));
  g.fillStyle = grad; g.fillRect(0, y - 44, w, 48);

  g.fillStyle = cfg.ridge; g.globalAlpha = .40;
  g.beginPath(); g.moveTo(0, y + 2);
  for (let x = 0; x <= w; x += 2) {
    const ang = (x / w) * Math.PI * 2;
    const m = noise.fbm(Math.cos(ang) * 3.4 + 5.1, Math.sin(ang) * 3.4 + 1.7, 4);
    g.lineTo(x, y - (1.5 + 9 * (m ** 2.0)));
  }
  g.lineTo(w, y + 2); g.fill();
  g.globalAlpha = 1;

  grad = g.createLinearGradient(0, y - 4, 0, y + 4);
  grad.addColorStop(0, cfg.haze + '00'); grad.addColorStop(.5, cfg.haze); grad.addColorStop(1, cfg.haze + '00');
  g.globalAlpha = cfg.line; g.fillStyle = grad; g.fillRect(0, y - 4, w, 8); g.globalAlpha = 1;

  g.save();
  g.globalCompositeOperation = 'overlay';
  g.fillStyle = g.createPattern(getGrain(), 'repeat');
  g.globalAlpha = cfg.grain; g.fillRect(0, 0, w, y);
  g.restore();

  const tex = new THREE.CanvasTexture(cv);
  tex.encoding = THREE.sRGBEncoding;
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.ClampToEdgeWrapping;
  tex.minFilter = THREE.LinearFilter;
  tex.magFilter = THREE.LinearFilter;
  tex.needsUpdate = true;
  skyTexCache[key] = tex;
  return tex;
}

let skyDomeMesh = null;
let skyDomePrevMesh = null;
let groundMesh = null;
let groundUniforms = null;
let currentHorizonKey = null;
let skyTransT = 1;
const SKY_TRANS_DUR = 1.1;
let gFrom = null, gTo = null;
let chargeBackdropMesh = null;
let chargeFloorMesh = null;
let chargeBackdropUniforms = null;
let chargeSweepLight = null;
let chargeSweepTopLight = null;
let chargeWaveClock = 0;
let skyBlend = 1;
let chargeBlend = 0;
let plateBright = 1.0;
let contactShadowMesh = null;
let horizonMode = 'sky'; // 'sky' | 'charge' | 'sr'

function initHorizon3D(scene) {
  if (skyDomeMesh) return;

  const skyGeo = new THREE.SphereGeometry(320, 48, 32);
  const prevSkyMat = new THREE.MeshBasicMaterial({
    map: buildSkyTexture('night'),
    side: THREE.BackSide,
    depthWrite: false,
    transparent: true,
    opacity: 1,
    fog: false,
    toneMapped: false
  });
  skyDomePrevMesh = new THREE.Mesh(skyGeo, prevSkyMat);
  skyDomePrevMesh.renderOrder = -9999;
  skyDomePrevMesh.frustumCulled = false;
  skyDomePrevMesh.visible = false;
  scene.add(skyDomePrevMesh);

  const skyMat = new THREE.MeshBasicMaterial({
    map: buildSkyTexture('night'),
    side: THREE.BackSide,
    depthWrite: false,
    transparent: true,
    opacity: 1,
    fog: false,
    toneMapped: false
  });
  skyDomeMesh = new THREE.Mesh(skyGeo, skyMat);
  skyDomeMesh.renderOrder = -9998;
  skyDomeMesh.frustumCulled = false;
  scene.add(skyDomeMesh);

  gFrom = {
    far: new THREE.Color('#283a56'), mid: new THREE.Color('#0f1a2d'), near: new THREE.Color('#04070f'),
    sheen: new THREE.Color('#9ab4d6'), pool: new THREE.Color('#8eb0dd'),
    sunDir: new THREE.Vector3(.65, .18, -.74).normalize(), params: new THREE.Vector4(.18, .14, 0, .07)
  };
  gTo = {
    far: new THREE.Color('#283a56'), mid: new THREE.Color('#0f1a2d'), near: new THREE.Color('#04070f'),
    sheen: new THREE.Color('#9ab4d6'), pool: new THREE.Color('#8eb0dd'),
    sunDir: new THREE.Vector3(.65, .18, -.74).normalize(), params: new THREE.Vector4(.18, .14, 0, .07)
  };

  groundUniforms = {
    uFar: { value: new THREE.Color('#283a56') },
    uMid: { value: new THREE.Color('#0f1a2d') },
    uNear: { value: new THREE.Color('#04070f') },
    uSheen: { value: new THREE.Color('#9ab4d6') },
    uPool: { value: new THREE.Color('#8eb0dd') },
    uSunDir: { value: new THREE.Vector3(.65, .18, -.74).normalize() },
    uParams: { value: new THREE.Vector4(.18, .14, 0, .07) },
    uOpacity: { value: 1.0 }
  };
  const groundMat = new THREE.ShaderMaterial({
    uniforms: groundUniforms,
    depthWrite: false,
    transparent: true,
    toneMapped: false,
    vertexShader: `
      varying vec3 vWorldPos;
      void main() {
        vec4 wp = modelMatrix * vec4(position, 1.0);
        vWorldPos = wp.xyz;
        gl_Position = projectionMatrix * viewMatrix * wp;
      }
    `,
    fragmentShader: `
      uniform vec3 uFar, uMid, uNear, uSheen, uPool, uSunDir;
      uniform vec4 uParams;
      uniform float uOpacity;
      varying vec3 vWorldPos;
      float hash21(vec2 p) {
        p = fract(p * vec2(123.34, 456.21));
        p += dot(p, p + 45.32);
        return fract(p.x * p.y);
      }
      float vnoise(vec2 p) {
        vec2 i = floor(p), f = fract(p);
        vec2 u = f * f * (3.0 - 2.0 * f);
        float a = hash21(i), b = hash21(i + vec2(1.0, 0.0));
        float c = hash21(i + vec2(0.0, 1.0)), d = hash21(i + vec2(1.0, 1.0));
        return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
      }
      void main() {
        vec2 xz = vWorldPos.xz;
        float dist = length(xz);
        float camDist = length(vWorldPos - cameraPosition);
        float n1 = vnoise(xz * 0.35) - 0.5;
        float n2 = (vnoise(xz * 1.8 + 11.3) - 0.5) * smoothstep(90.0, 14.0, camDist);
        float n3 = (vnoise(xz * 8.5 + 27.1) - 0.5) * smoothstep(32.0, 5.0, camDist);
        float n4 = (vnoise(xz * 34.0 + 5.7) - 0.5) * smoothstep(14.0, 2.5, camDist);
        float tex = n1 * 0.34 + n2 * 0.28 + n3 * 0.22 + n4 * 0.16;

        float tMid = smoothstep(2.0, 22.0, dist);
        float tFar = smoothstep(16.0, 125.0, dist);
        vec3 col = mix(uNear, uMid, tMid);
        col = mix(col, uFar, tFar);
        col *= (1.0 + tex * uParams.y * 2.8);

        vec3 V = normalize(cameraPosition - vWorldPos);
        float fres = pow(1.0 - max(V.y, 0.0), 4.2);
        vec3 R = reflect(-V, normalize(vec3(tex * 0.08, 1.0, tex * 0.08)));
        float sunSpec = pow(max(dot(R, uSunDir), 0.0), 18.0);
        col += uSheen * (uParams.x * fres * (0.6 + 0.4 * smoothstep(6.0, 45.0, dist)) * (1.0 + tex * 1.1));
        col += uSheen * (uParams.z * sunSpec * smoothstep(4.0, 36.0, dist));

        float pool = exp(-dot(xz, xz) / 38.0) * uParams.w;
        col += uPool * pool;

        float alpha = (1.0 - smoothstep(170.0, 255.0, dist)) * uOpacity;
        gl_FragColor = vec4(col, alpha);
      }
    `
  });
  groundMesh = new THREE.Mesh(new THREE.CircleGeometry(260, 72), groundMat);
  groundMesh.rotation.x = -Math.PI / 2;
  groundMesh.position.y = -0.008;
  groundMesh.renderOrder = -50;
  scene.add(groundMesh);

  // Studio backlit emerald-green wall + dark floor for charging mode (sweeps front -> rear, tracing roofline & waist)
  chargeBackdropUniforms = {
    uSweepZ: { value: 16.5 },
    uSweepAmp: { value: 0 },
    uFade: { value: 0 }
  };
  const backGeo = new THREE.PlaneGeometry(46, 20);
  // Placed behind the car (-x side when camera is on +x side), facing +x
  backGeo.rotateY(Math.PI / 2);
  const backMat = new THREE.ShaderMaterial({
    uniforms: chargeBackdropUniforms,
    transparent: true,
    depthWrite: false,
    toneMapped: false,
    vertexShader: `
      varying vec3 vWorldPos;
      void main() {
        vec4 wp = modelMatrix * vec4(position, 1.0);
        vWorldPos = wp.xyz;
        gl_Position = projectionMatrix * viewMatrix * wp;
      }
    `,
    fragmentShader: `
      uniform float uSweepZ, uSweepAmp, uFade;
      varying vec3 vWorldPos;
      void main() {
        float y = vWorldPos.y;
        float z = vWorldPos.z;
        // Crisp studio horizon line right at y = 0: ultra-dark floor below, restrained emerald backlight above
        float aboveFloor = smoothstep(-0.02, 0.05, y);
        // Rich ambient emerald halo behind the car silhouette (always glows cleanly behind roofline & rear)
        float baseGlow = exp(-(z * z) / 28.0) * exp(-((y - 1.25) * (y - 1.25)) / 5.6);
        // Wide soft emerald light sweeping smoothly from far left of screen (+z) all the way off the right edge (-z)
        float dz = z - uSweepZ;
        float sweepGlow = exp(-(dz * dz) / 14.0) * exp(-((y - 1.15) * (y - 1.15)) / 4.8) * uSweepAmp;

        float g = (baseGlow * 0.78 + sweepGlow * 0.62) * aboveFloor;
        vec3 deep = vec3(0.004, 0.032, 0.018);
        vec3 emerald = vec3(0.08, 0.46, 0.25);
        vec3 bright = vec3(0.18, 0.70, 0.38);

        vec3 col = deep * aboveFloor + emerald * g + bright * pow(clamp(g, 0.0, 1.0), 1.8) * 0.32;
        float alpha = clamp(aboveFloor * (0.14 + g * 1.15) * uFade, 0.0, 1.0);
        gl_FragColor = vec4(col * uFade, alpha);
      }
    `
  });
  chargeBackdropMesh = new THREE.Mesh(backGeo, backMat);
  chargeBackdropMesh.position.set(-6.5, 4.5, 0);
  chargeBackdropMesh.renderOrder = -30;
  chargeBackdropMesh.visible = false;
  scene.add(chargeBackdropMesh);

  // Near-black studio floor with ONLY subtle diffused emerald bounce from the sweeping backlight behind the car
  const floorMat = new THREE.ShaderMaterial({
    uniforms: chargeBackdropUniforms,
    transparent: true,
    depthWrite: false,
    toneMapped: false,
    vertexShader: `
      varying vec3 vWorldPos;
      void main() {
        vec4 wp = modelMatrix * vec4(position, 1.0);
        vWorldPos = wp.xyz;
        gl_Position = projectionMatrix * viewMatrix * wp;
      }
    `,
    fragmentShader: `
      uniform float uSweepZ, uSweepAmp, uFade;
      varying vec3 vWorldPos;
      void main() {
        float x = vWorldPos.x;
        float z = vWorldPos.z;
        // Balanced subtle emerald sheen on the dark studio floor, with a soft shadow under/in front of the car
        float backProx = smoothstep(3.8, -6.5, x);
        float dz = z - uSweepZ;
        float bounce = (exp(-(z * z) / 26.0) * 0.48 + exp(-(dz * dz) / 14.0) * 0.62 * uSweepAmp) * pow(backProx, 1.28);
        // Car body softly blocks backlight onto the floor directly beneath and slightly in front (+x) of the car
        float underCar = exp(-((z * z) / 5.2)) * smoothstep(-1.1, 0.5, x) * (1.0 - smoothstep(1.1, 3.6, x));
        float shadow = 1.0 - 0.76 * underCar;
        vec3 col = vec3(0.016, 0.096, 0.052) * bounce * shadow;
        gl_FragColor = vec4(col, uFade);
      }
    `
  });
  chargeFloorMesh = new THREE.Mesh(new THREE.PlaneGeometry(50, 50), floorMat);
  chargeFloorMesh.rotation.x = -Math.PI / 2;
  chargeFloorMesh.position.y = -0.009;
  chargeFloorMesh.renderOrder = -25;
  chargeFloorMesh.visible = false;
  scene.add(chargeFloorMesh);

  // Focused top-side sweeping rim light that glides from front (+z) -> rear (-z), tracing hood, roofline & waist line!
  chargeSweepLight = new THREE.PointLight(0x88f5be, 0, 11, 1.6);
  chargeSweepLight.visible = false;
  scene.add(chargeSweepLight);
  chargeSweepTopLight = new THREE.DirectionalLight(0x6de6a8, 0);
  chargeSweepTopLight.position.set(1.2, 6.0, 0.4);
  chargeSweepTopLight.visible = false;
  scene.add(chargeSweepTopLight);
}

function paintHorizon(key) {
  const k = SKIES[key] ? key : 'night';
  const cfg = SKIES[k];
  const nextTex = buildSkyTexture(k);
  if (!currentHorizonKey || !groundUniforms || !skyDomeMesh) {
    currentHorizonKey = k;
    skyTransT = 1;
    if (skyDomeMesh && skyDomeMesh.material) {
      skyDomeMesh.material.map = nextTex;
      skyDomeMesh.material.needsUpdate = true;
    }
    if (skyDomePrevMesh) skyDomePrevMesh.visible = false;
    if (groundUniforms) {
      groundUniforms.uFar.value.set(cfg.ground.far);
      groundUniforms.uMid.value.set(cfg.ground.mid);
      groundUniforms.uNear.value.set(cfg.ground.near);
      groundUniforms.uSheen.value.set(cfg.ground.sheen);
      groundUniforms.uPool.value.set(cfg.pool[0]);
      groundUniforms.uSunDir.value.set(cfg.ground.sunDir[0], cfg.ground.sunDir[1], cfg.ground.sunDir[2]).normalize();
      groundUniforms.uParams.value.set(cfg.ground.sheenA, cfg.ground.tex, cfg.ground.glint, cfg.pool[1]);
      if (gTo) {
        gTo.far.copy(groundUniforms.uFar.value); gTo.mid.copy(groundUniforms.uMid.value); gTo.near.copy(groundUniforms.uNear.value);
        gTo.sheen.copy(groundUniforms.uSheen.value); gTo.pool.copy(groundUniforms.uPool.value);
        gTo.sunDir.copy(groundUniforms.uSunDir.value); gTo.params.copy(groundUniforms.uParams.value);
      }
    }
    return;
  }
  if (k === currentHorizonKey) return;
  currentHorizonKey = k;

  // Crossfade sky dome from current dominant sky texture -> new sky texture
  if (skyDomePrevMesh && skyDomeMesh) {
    if (skyTransT >= 0.45 || !skyDomePrevMesh.visible) {
      skyDomePrevMesh.material.map = skyDomeMesh.material.map;
      skyDomePrevMesh.material.needsUpdate = true;
    }
    skyDomePrevMesh.visible = true;
    skyDomeMesh.material.map = nextTex;
    skyDomeMesh.material.opacity = 0;
    skyDomeMesh.material.needsUpdate = true;
  }

  // Snapshot live ground state (even mid-transition) and smoothly glide to new ground palette
  if (gFrom && gTo && groundUniforms) {
    gFrom.far.copy(groundUniforms.uFar.value);
    gFrom.mid.copy(groundUniforms.uMid.value);
    gFrom.near.copy(groundUniforms.uNear.value);
    gFrom.sheen.copy(groundUniforms.uSheen.value);
    gFrom.pool.copy(groundUniforms.uPool.value);
    gFrom.sunDir.copy(groundUniforms.uSunDir.value);
    gFrom.params.copy(groundUniforms.uParams.value);

    gTo.far.set(cfg.ground.far);
    gTo.mid.set(cfg.ground.mid);
    gTo.near.set(cfg.ground.near);
    gTo.sheen.set(cfg.ground.sheen);
    gTo.pool.set(cfg.pool[0]);
    gTo.sunDir.set(cfg.ground.sunDir[0], cfg.ground.sunDir[1], cfg.ground.sunDir[2]).normalize();
    gTo.params.set(cfg.ground.sheenA, cfg.ground.tex, cfg.ground.glint, cfg.pool[1]);
  }
  skyTransT = 0;
}

function setHorizonMode(mode) {
  const prev = horizonMode;
  horizonMode = mode || 'sky';
  if (horizonMode === 'charge' && prev !== 'charge') chargeWaveClock = 0.4;
}

function updateHorizonFrame(camera, dt) {
  const tgtSky = horizonMode === 'sky' ? 1 : 0;
  const tgtChg = horizonMode === 'charge' ? 1 : 0;
  skyBlend += (tgtSky - skyBlend) * Math.min(1, dt * 2.6);
  chargeBlend += (tgtChg - chargeBlend) * Math.min(1, dt * 2.8);
  if (Math.abs(tgtSky - skyBlend) < 0.004) skyBlend = tgtSky;
  if (Math.abs(tgtChg - chargeBlend) < 0.004) chargeBlend = tgtChg;

  let skyMix = 1;
  if (skyTransT < 1) {
    skyTransT = Math.min(1, skyTransT + dt / SKY_TRANS_DUR);
    skyMix = skyTransT < 0.5
      ? 4 * skyTransT * skyTransT * skyTransT
      : 1 - Math.pow(-2 * skyTransT + 2, 3) / 2;
    if (groundUniforms && gFrom && gTo) {
      groundUniforms.uFar.value.lerpColors(gFrom.far, gTo.far, skyMix);
      groundUniforms.uMid.value.lerpColors(gFrom.mid, gTo.mid, skyMix);
      groundUniforms.uNear.value.lerpColors(gFrom.near, gTo.near, skyMix);
      groundUniforms.uSheen.value.lerpColors(gFrom.sheen, gTo.sheen, skyMix);
      groundUniforms.uPool.value.lerpColors(gFrom.pool, gTo.pool, skyMix);
      groundUniforms.uSunDir.value.lerpVectors(gFrom.sunDir, gTo.sunDir, skyMix).normalize();
      groundUniforms.uParams.value.lerpVectors(gFrom.params, gTo.params, skyMix);
    }
  }

  if (skyDomeMesh) {
    const showSky = skyBlend > 0.005;
    skyDomeMesh.visible = showSky;
    if (showSky) {
      skyDomeMesh.material.opacity = skyBlend * skyMix;
      if (camera) skyDomeMesh.position.copy(camera.position);
      if (window.__p7SkyMesh) {
        skyDomeMesh.rotation.y = window.__p7SkyMesh.rotation.y;
        window.__p7SkyMesh.visible = false;
      }
    }
    if (skyDomePrevMesh) {
      const showPrev = showSky && skyTransT < 1;
      skyDomePrevMesh.visible = showPrev;
      if (showPrev) {
        skyDomePrevMesh.material.opacity = skyBlend;
        if (camera) skyDomePrevMesh.position.copy(camera.position);
        skyDomePrevMesh.rotation.y = skyDomeMesh.rotation.y;
      }
    }
  }
  if (groundMesh && groundUniforms) {
    groundMesh.visible = skyBlend > 0.005;
    groundUniforms.uOpacity.value = skyBlend;
  }
  if (contactShadowMesh) {
    contactShadowMesh.visible = skyBlend > 0.005;
    contactShadowMesh.material.opacity = skyBlend;
  }
  const showCharge = chargeBlend > 0.005;
  if (chargeBackdropMesh) chargeBackdropMesh.visible = showCharge;
  if (chargeFloorMesh) chargeFloorMesh.visible = showCharge;
  if (chargeSweepLight) chargeSweepLight.visible = showCharge;
  if (chargeSweepTopLight) { chargeSweepTopLight.visible = showCharge; chargeSweepTopLight.intensity = 0.02 * chargeBlend; }
  if (chargeBackdropUniforms && showCharge) {
    chargeWaveClock += dt;
    // 10.0s calm, serene sweep completely off-screen left (+16.5) -> off-screen right (-16.5), followed by a 1.0s pause
    const sweepDur = 10.0;
    const pauseDur = 1.0;
    const t = chargeWaveClock % (sweepDur + pauseDur);
    if (t < sweepDur) {
      const p = t / sweepDur;
      const sweepZ = 16.5 - p * 33.0;
      const amp = smooth(0.0, 0.12, p) * (1.0 - smooth(0.88, 1.0, p));
      chargeBackdropUniforms.uSweepZ.value = sweepZ;
      chargeBackdropUniforms.uSweepAmp.value = amp;
      chargeBackdropUniforms.uFade.value = chargeBlend;
      if (chargeSweepLight) {
        const overCar = Math.exp(-(sweepZ * sweepZ) / 12.0);
        chargeSweepLight.position.set(0.15, 2.55, Math.max(-4.5, Math.min(4.5, sweepZ)));
        chargeSweepLight.intensity = 4.2 * overCar * amp * chargeBlend;
      }
    } else {
      // 1-second pause after green light has completely exited the right edge
      chargeBackdropUniforms.uSweepZ.value = 16.5;
      chargeBackdropUniforms.uSweepAmp.value = 0.0;
      chargeBackdropUniforms.uFade.value = chargeBlend;
      if (chargeSweepLight) chargeSweepLight.intensity = 0;
    }
  }
  if (window.__P7CarPlate && typeof window.__P7CarPlate.setBrightness === 'function') {
    const skyPlate = (horizonMode === 'sky' && currentHorizonKey === 'night') ? 0.38 : 1.0;
    const tgtPlate = skyPlate * (1 - chargeBlend) + 0.18 * chargeBlend;
    plateBright += (tgtPlate - plateBright) * Math.min(1, dt * 3.2);
    if (Math.abs(tgtPlate - plateBright) < 0.004) plateBright = tgtPlate;
    window.__P7CarPlate.setBrightness(plateBright);
  }
}

function addContactShadow(scene, box) {
  const canvas = document.createElement('canvas');
  canvas.width = 512; canvas.height = 1024;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#010104';
  function oval(x, y, rx, ry, blur, opacity) {
    ctx.save();
    ctx.filter = 'blur(' + blur + 'px)';
    ctx.globalAlpha = opacity;
    ctx.beginPath();
    ctx.ellipse(x, y, rx, ry, 0, 0, Math.PI * 2);
    ctx.fill();
    ctx.restore();
  }
  function pill(x, y, w, h, r, blur, opacity) {
    ctx.save();
    ctx.filter = 'blur(' + blur + 'px)';
    ctx.globalAlpha = opacity;
    ctx.beginPath();
    ctx.roundRect(x - w / 2, y - h / 2, w, h, r);
    ctx.fill();
    ctx.restore();
  }
  oval(252, 514, 132, 310, 44, .34);
  pill(256, 512, 186, 510, 82, 22, .68);
  pill(256, 512, 152, 460, 66, 10, .86);
  for (const x of [174, 338]) for (const y of [356, 668]) oval(x, y, 22, 34, 6, .95);
  ctx.save();
  ctx.globalCompositeOperation = 'destination-in';
  ctx.translate(256, 512);
  ctx.scale(256, 512);
  const mask = ctx.createRadialGradient(0, 0, 0.55, 0, 0, 0.98);
  mask.addColorStop(0, 'rgba(0,0,0,1)');
  mask.addColorStop(0.75, 'rgba(0,0,0,0.65)');
  mask.addColorStop(1, 'rgba(0,0,0,0)');
  ctx.fillStyle = mask;
  ctx.fillRect(-1, -1, 2, 2);
  ctx.restore();

  const size = box.getSize(new THREE.Vector3());
  const tex = new THREE.CanvasTexture(canvas);
  tex.needsUpdate = true;
  const mat = new THREE.MeshBasicMaterial({ map: tex, transparent: true, depthWrite: false });
  const plane = new THREE.Mesh(new THREE.PlaneGeometry(size.x * 2.45, size.z * 1.92), mat);
  box.getCenter(plane.position); plane.position.y = -0.004;
  plane.rotation.x = -Math.PI / 2; plane.renderOrder = -10;
  contactShadowMesh = plane;
  scene.add(plane);
}
