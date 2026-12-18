import * as THREE from "three";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";

// MC Maps — Google Maps-style 3D Voxel Terrain Viewer (Three.js)
let container = null;
let renderer = null;
let scene = null;
let camera = null;
let controls = null;
let animFrameId = null;
let isOpen = false;

let terrainMesh = null;
let waterMesh = null;
let markerGroup = null;
let sunLight = null;
let hemiLight = null;

let currentDimSlug = "overworld";
let currentLayer = "surface";
let loadedCenterX = 0;
let loadedCenterZ = 0;
let loadedBaseY = 64;
let isFetching = false;
let latestPlayers = [];
let latestPins = [];
let dotNetRef = null;

const GRID_RADIUS = 72; // 145x145 = 21,025 columns per window

function normalizeSlug(dim) {
    if (!dim) return "overworld";
    const d = dim.toLowerCase();
    if (d.includes("nether")) return "the_nether";
    if (d.includes("end")) return "the_end";
    return "overworld";
}

function applyAtmosphere() {
    if (!scene || !sunLight || !hemiLight) return;

    let bg = 0x7eb8e8;
    let fogDensity = 0.0042;
    let sunIntensity = 1.15;
    let hemiIntensity = 0.72;

    if (currentLayer === "night") {
        bg = 0x0b1120;
        fogDensity = 0.0055;
        sunIntensity = 0.45;
        hemiIntensity = 0.45;
    } else if (currentDimSlug === "the_nether") {
        bg = 0x2a0e0e;
        fogDensity = 0.0065;
        sunIntensity = 0.75;
        hemiIntensity = 0.65;
    } else if (currentDimSlug === "the_end") {
        bg = 0x0d0918;
        fogDensity = 0.0048;
        sunIntensity = 0.75;
        hemiIntensity = 0.6;
    }

    scene.background = new THREE.Color(bg);
    scene.fog = new THREE.FogExp2(bg, fogDensity);
    sunLight.intensity = sunIntensity;
    hemiLight.intensity = hemiIntensity;
}

function ensureScene(elementId) {
    if (renderer) return;
    container = document.getElementById(elementId);
    if (!container) return;

    scene = new THREE.Scene();

    camera = new THREE.PerspectiveCamera(
        52,
        container.clientWidth / Math.max(container.clientHeight, 1),
        0.5,
        900
    );

    renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: "high-performance" });
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.setSize(container.clientWidth, container.clientHeight);
    container.appendChild(renderer.domElement);

    // Lighting
    hemiLight = new THREE.HemisphereLight(0xdbeafe, 0x334155, 0.72);
    scene.add(hemiLight);

    sunLight = new THREE.DirectionalLight(0xfffbeb, 1.15);
    sunLight.position.set(120, 220, 80);
    scene.add(sunLight);

    markerGroup = new THREE.Group();
    scene.add(markerGroup);

    // Google Maps-style OrbitControls: Left-drag = pan, Right-drag (or Ctrl+drag) = tilt & orbit, Wheel = zoom
    controls = new OrbitControls(camera, renderer.domElement);
    controls.enableDamping = true;
    controls.dampingFactor = 0.08;
    controls.screenSpacePanning = false;
    controls.minDistance = 8;
    controls.maxDistance = 175;
    controls.maxPolarAngle = Math.PI * 0.475; // Allows low street-level tilt without clipping underground
    controls.mouseButtons = {
        LEFT: THREE.MOUSE.PAN,
        MIDDLE: THREE.MOUSE.DOLLY,
        RIGHT: THREE.MOUSE.ROTATE
    };

    controls.addEventListener("end", () => {
        if (!isOpen) return;
        const tx = Math.round(controls.target.x);
        const tz = Math.round(controls.target.z);
        const dist = Math.hypot(tx - loadedCenterX, tz - loadedCenterZ);
        if (dist > 34 && !isFetching) {
            loadTopology(tx, tz);
        }
        dotNetRef?.invokeMethodAsync("On3DCameraMoved", tx, tz);
    });

    window.addEventListener("resize", handleResize);
    applyAtmosphere();
}

function handleResize() {
    if (!renderer || !camera || !container) return;
    const w = container.clientWidth;
    const h = Math.max(container.clientHeight, 1);
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
    renderer.setSize(w, h);
}

function pushQuad(pos, norm, col, x0, y0, z0, x1, y1, z1, x2, y2, z2, x3, y3, z3, nx, ny, nz, r, g, b) {
    // Two triangles: (0,1,2) and (0,2,3)
    pos.push(
        x0, y0, z0, x1, y1, z1, x2, y2, z2,
        x0, y0, z0, x2, y2, z2, x3, y3, z3
    );
    for (let i = 0; i < 6; i++) {
        norm.push(nx, ny, nz);
        col.push(r, g, b);
    }
}

function buildTerrainMeshes(grid) {
    const size = grid.size;
    const minX = grid.minX;
    const minZ = grid.minZ;
    const heights = grid.heights;
    const colors = grid.colors;
    const waterDepth = grid.waterDepth;
    const VOID_Y = -32768;

    const sPos = [], sNorm = [], sCol = [];
    const wPos = [], wNorm = [], wCol = [];

    const solidHeightAt = (gx, gz) => {
        if (gx < 0 || gz < 0 || gx >= size || gz >= size) return VOID_Y;
        const idx = gz * size + gx;
        const y = heights[idx];
        if (y === VOID_Y) return VOID_Y;
        const wd = waterDepth[idx];
        return wd > 0 ? y - wd : y;
    };

    for (let gz = 0; gz < size; gz++) {
        const wz = minZ + gz;
        for (let gx = 0; gx < size; gx++) {
            const idx = gz * size + gx;
            const rawY = heights[idx];
            if (rawY === VOID_Y) continue;

            const wx = minX + gx;
            const wd = waterDepth[idx];
            const rgb = colors[idx];
            let r = ((rgb >> 16) & 255) / 255;
            let g = ((rgb >> 8) & 255) / 255;
            let b = (rgb & 255) / 255;

            // Subtle checkerboard micro-contrast for crisp Minecraft block edges
            if (((wx + wz) & 1) === 0) {
                r *= 0.975; g *= 0.975; b *= 0.975;
            }

            if (wd > 0) {
                // Translucent water surface at rawY + 0.88
                const wy = rawY + 0.88;
                pushQuad(
                    wPos, wNorm, wCol,
                    wx, wy, wz + 1,
                    wx + 1, wy, wz + 1,
                    wx + 1, wy, wz,
                    wx, wy, wz,
                    0, 1, 0,
                    r, g, b
                );

                // Render riverbed underneath water
                const bedY = rawY - wd + 1;
                pushQuad(
                    sPos, sNorm, sCol,
                    wx, bedY, wz + 1,
                    wx + 1, bedY, wz + 1,
                    wx + 1, bedY, wz,
                    wx, bedY, wz,
                    0, 1, 0,
                    0.46, 0.44, 0.36
                );
                continue;
            }

            const topY = rawY + 1;

            // Top face (+Y)
            pushQuad(
                sPos, sNorm, sCol,
                wx, topY, wz + 1,
                wx + 1, topY, wz + 1,
                wx + 1, topY, wz,
                wx, topY, wz,
                0, 1, 0,
                r, g, b
            );

            // Exposed side faces wherever neighbor is lower
            const maxDrop = 22;

            // North (-Z)
            const nN = solidHeightAt(gx, gz - 1);
            if (nN < rawY) {
                const botY = nN === VOID_Y ? topY - 4 : Math.max(nN + 1, topY - maxDrop);
                pushQuad(
                    sPos, sNorm, sCol,
                    wx + 1, botY, wz,
                    wx, botY, wz,
                    wx, topY, wz,
                    wx + 1, topY, wz,
                    0, 0, -1,
                    r * 0.82, g * 0.82, b * 0.82
                );
            }

            // South (+Z)
            const nS = solidHeightAt(gx, gz + 1);
            if (nS < rawY) {
                const botY = nS === VOID_Y ? topY - 4 : Math.max(nS + 1, topY - maxDrop);
                pushQuad(
                    sPos, sNorm, sCol,
                    wx, botY, wz + 1,
                    wx + 1, botY, wz + 1,
                    wx + 1, topY, wz + 1,
                    wx, topY, wz + 1,
                    0, 0, 1,
                    r * 0.86, g * 0.86, b * 0.86
                );
            }

            // West (-X)
            const nW = solidHeightAt(gx - 1, gz);
            if (nW < rawY) {
                const botY = nW === VOID_Y ? topY - 4 : Math.max(nW + 1, topY - maxDrop);
                pushQuad(
                    sPos, sNorm, sCol,
                    wx, botY, wz,
                    wx, botY, wz + 1,
                    wx, topY, wz + 1,
                    wx, topY, wz,
                    -1, 0, 0,
                    r * 0.72, g * 0.72, b * 0.72
                );
            }

            // East (+X)
            const nE = solidHeightAt(gx + 1, gz);
            if (nE < rawY) {
                const botY = nE === VOID_Y ? topY - 4 : Math.max(nE + 1, topY - maxDrop);
                pushQuad(
                    sPos, sNorm, sCol,
                    wx + 1, botY, wz + 1,
                    wx + 1, botY, wz,
                    wx + 1, topY, wz,
                    wx + 1, topY, wz + 1,
                    1, 0, 0,
                    r * 0.76, g * 0.76, b * 0.76
                );
            }
        }
    }

    if (terrainMesh) {
        scene.remove(terrainMesh);
        terrainMesh.geometry.dispose();
        terrainMesh.material.dispose();
    }
    if (waterMesh) {
        scene.remove(waterMesh);
        waterMesh.geometry.dispose();
        waterMesh.material.dispose();
    }

    const sGeo = new THREE.BufferGeometry();
    sGeo.setAttribute("position", new THREE.Float32BufferAttribute(sPos, 3));
    sGeo.setAttribute("normal", new THREE.Float32BufferAttribute(sNorm, 3));
    sGeo.setAttribute("color", new THREE.Float32BufferAttribute(sCol, 3));
    const sMat = new THREE.MeshLambertMaterial({ vertexColors: true });
    terrainMesh = new THREE.Mesh(sGeo, sMat);
    scene.add(terrainMesh);

    if (wPos.length > 0) {
        const wGeo = new THREE.BufferGeometry();
        wGeo.setAttribute("position", new THREE.Float32BufferAttribute(wPos, 3));
        wGeo.setAttribute("normal", new THREE.Float32BufferAttribute(wNorm, 3));
        wGeo.setAttribute("color", new THREE.Float32BufferAttribute(wCol, 3));
        const wMat = new THREE.MeshLambertMaterial({
            vertexColors: true,
            transparent: true,
            opacity: 0.74,
            depthWrite: false
        });
        waterMesh = new THREE.Mesh(wGeo, wMat);
        scene.add(waterMesh);
    }
}

function createLabelSprite(text, bgColor) {
    const canvas = document.createElement("canvas");
    const ctx = canvas.getContext("2d");
    ctx.font = "600 26px Segoe UI, sans-serif";
    const textW = Math.ceil(ctx.measureText(text).width);
    canvas.width = textW + 32;
    canvas.height = 46;

    ctx.fillStyle = bgColor || "rgba(15, 23, 42, 0.88)";
    ctx.beginPath();
    ctx.roundRect(2, 2, canvas.width - 4, canvas.height - 4, 12);
    ctx.fill();
    ctx.strokeStyle = "rgba(255,255,255,0.35)";
    ctx.lineWidth = 2;
    ctx.stroke();

    ctx.font = "600 26px Segoe UI, sans-serif";
    ctx.fillStyle = "#ffffff";
    ctx.textAlign = "center";
    ctx.textBaseline = "middle";
    ctx.fillText(text, canvas.width / 2, canvas.height / 2);

    const tex = new THREE.CanvasTexture(canvas);
    const mat = new THREE.SpriteMaterial({ map: tex, transparent: true, depthTest: false });
    const sprite = new THREE.Sprite(mat);
    sprite.scale.set(canvas.width / 28, canvas.height / 28, 1);
    sprite.renderOrder = 999;
    return sprite;
}

function rebuildMarkers() {
    if (!markerGroup) return;
    while (markerGroup.children.length > 0) {
        const child = markerGroup.children.pop();
        child.geometry?.dispose();
        child.material?.map?.dispose();
        child.material?.dispose();
    }

    // 3D Player Beacons
    for (const p of latestPlayers) {
        if (normalizeSlug(p.dimension) !== currentDimSlug) continue;
        const beamGeo = new THREE.CylinderGeometry(0.28, 0.28, 18, 10);
        const beamMat = new THREE.MeshBasicMaterial({ color: 0x4285f4, transparent: true, opacity: 0.72 });
        const beam = new THREE.Mesh(beamGeo, beamMat);
        beam.position.set(p.x, p.y + 9, p.z);
        markerGroup.add(beam);

        const headGeo = new THREE.SphereGeometry(0.85, 12, 12);
        const headMat = new THREE.MeshBasicMaterial({ color: 0xffffff });
        const head = new THREE.Mesh(headGeo, headMat);
        head.position.set(p.x, p.y + 1.8, p.z);
        markerGroup.add(head);

        const label = createLabelSprite(p.name, "rgba(37, 99, 235, 0.92)");
        label.position.set(p.x, p.y + 19.5, p.z);
        markerGroup.add(label);
    }

    // 3D Pin Beacons
    for (const pin of latestPins) {
        if (normalizeSlug(pin.dimension) !== currentDimSlug) continue;
        const col = new THREE.Color(pin.color || "#EA4335");
        const pinGeo = new THREE.CylinderGeometry(0.18, 0.05, 12, 8);
        const pinMat = new THREE.MeshBasicMaterial({ color: col });
        const pole = new THREE.Mesh(pinGeo, pinMat);
        pole.position.set(pin.x + 0.5, pin.y + 6, pin.z + 0.5);
        markerGroup.add(pole);

        const orbGeo = new THREE.SphereGeometry(0.75, 12, 12);
        const orbMat = new THREE.MeshBasicMaterial({ color: col });
        const orb = new THREE.Mesh(orbGeo, orbMat);
        orb.position.set(pin.x + 0.5, pin.y + 12.2, pin.z + 0.5);
        markerGroup.add(orb);

        const label = createLabelSprite(pin.name, "rgba(15, 23, 42, 0.9)");
        label.position.set(pin.x + 0.5, pin.y + 15.2, pin.z + 0.5);
        markerGroup.add(label);
    }
}

async function loadTopology(centerX, centerZ, repositionCamera = false) {
    isFetching = true;
    try {
        const url = `/api/topology/${currentDimSlug}?x=${Math.round(centerX)}&z=${Math.round(centerZ)}&radius=${GRID_RADIUS}&layer=${currentLayer}`;
        const resp = await fetch(url);
        if (!resp.ok) return;
        const grid = await resp.json();

        loadedCenterX = Math.round(centerX);
        loadedCenterZ = Math.round(centerZ);
        loadedBaseY = grid.baseY || 64;

        buildTerrainMeshes(grid);

        if (repositionCamera && controls && camera) {
            controls.target.set(loadedCenterX, loadedBaseY, loadedCenterZ);
            camera.position.set(loadedCenterX + 34, loadedBaseY + 38, loadedCenterZ + 44);
            controls.update();
        }
    } finally {
        isFetching = false;
    }
}

function animate() {
    if (!isOpen) return;
    animFrameId = requestAnimationFrame(animate);
    controls?.update();
    renderer?.render(scene, camera);
}

window.mcMaps3D = {
    async open(elementId, blazorRef, dimSlug, layer, x, z, players, pins) {
        dotNetRef = blazorRef;
        currentDimSlug = dimSlug || "overworld";
        currentLayer = layer || "surface";
        latestPlayers = players || [];
        latestPins = pins || [];

        ensureScene(elementId);
        applyAtmosphere();
        handleResize();

        isOpen = true;
        await loadTopology(x || 0, z || 0, true);
        rebuildMarkers();
        animate();
    },

    close() {
        isOpen = false;
        if (animFrameId) {
            cancelAnimationFrame(animFrameId);
            animFrameId = null;
        }
    },

    async setDimensionAndLayer(dimSlug, layer) {
        currentDimSlug = dimSlug;
        currentLayer = layer;
        applyAtmosphere();
        if (isOpen) {
            await loadTopology(loadedCenterX, loadedCenterZ, false);
            rebuildMarkers();
        }
    },

    async flyTo(x, z) {
        if (!isOpen) return;
        await loadTopology(x, z, true);
        rebuildMarkers();
    },

    renderPlayers(players) {
        latestPlayers = players || [];
        if (isOpen) rebuildMarkers();
    },

    renderPins(pins) {
        latestPins = pins || [];
        if (isOpen) rebuildMarkers();
    },

    getCenter() {
        if (!controls) return { x: loadedCenterX, z: loadedCenterZ };
        return { x: Math.round(controls.target.x), z: Math.round(controls.target.z) };
    },

    zoomIn() {
        if (!camera || !controls) return;
        const dir = new THREE.Vector3().subVectors(controls.target, camera.position);
        if (dir.length() > 10) {
            camera.position.addScaledVector(dir, 0.25);
            controls.update();
        }
    },

    zoomOut() {
        if (!camera || !controls) return;
        const dir = new THREE.Vector3().subVectors(camera.position, controls.target);
        if (dir.length() < 160) {
            camera.position.addScaledVector(dir, 0.30);
            controls.update();
        }
    },

    resetTilt() {
        if (!camera || !controls) return;
        const t = controls.target;
        camera.position.set(t.x + 28, t.y + 34, t.z + 36);
        controls.update();
    }
};
