// MC Maps — Leaflet + SignalR interactive Google Maps-style Minecraft map engine
window.mcMaps = (() => {
    let map = null;
    let tileLayer = null;
    let gridLayer = null;
    let dotNetRef = null;
    let hubConnection = null;

    let currentDimSlug = "overworld";
    let currentLayer = "surface";
    let followingUuid = null;

    const playerMarkers = new Map();
    const pinMarkers = new Map();
    let measureMode = false;
    let measurePoints = [];
    let measureLine = null;
    let measureTooltip = null;
    let lastInspectAt = 0;

    // Custom CRS: 1 pixel = 1 block at native zoom 4; +X = East (right), +Z = South (down)
    const MinecraftCRS = L.extend({}, L.CRS.Simple, {
        transformation: new L.Transformation(1 / 16, 0, -1 / 16, 0)
    });

    function blockToLatLng(x, z) {
        return L.latLng(-z, x);
    }

    function latLngToBlock(latlng) {
        return {
            x: Math.floor(latlng.lng),
            z: Math.floor(-latlng.lat)
        };
    }

    function createBlockGridLayer() {
        const Grid = L.GridLayer.extend({
            createTile: function (coords) {
                const tile = document.createElement("canvas");
                const size = this.getTileSize();
                tile.width = size.x;
                tile.height = size.y;
                if (coords.z < 7) return tile;

                const ctx = tile.getContext("2d");
                const step = Math.pow(2, coords.z - 4); // pixels per block (8 at z=7, 16 at z=8)
                ctx.strokeStyle = "rgba(255, 255, 255, 0.14)";
                ctx.lineWidth = 1;
                ctx.beginPath();
                for (let x = 0; x <= size.x; x += step) {
                    ctx.moveTo(x + 0.5, 0);
                    ctx.lineTo(x + 0.5, size.y);
                }
                for (let y = 0; y <= size.y; y += step) {
                    ctx.moveTo(0, y + 0.5);
                    ctx.lineTo(size.x, y + 0.5);
                }
                ctx.stroke();

                // Highlight chunk borders (every 16 blocks)
                ctx.strokeStyle = "rgba(66, 133, 244, 0.35)";
                ctx.lineWidth = 1.5;
                const chunkStep = step * 16;
                ctx.beginPath();
                for (let x = 0; x <= size.x; x += chunkStep) {
                    ctx.moveTo(x + 0.5, 0);
                    ctx.lineTo(x + 0.5, size.y);
                }
                for (let y = 0; y <= size.y; y += chunkStep) {
                    ctx.moveTo(0, y + 0.5);
                    ctx.lineTo(size.x, y + 0.5);
                }
                ctx.stroke();
                return tile;
            }
        });
        return new Grid({ zIndex: 20, opacity: 0.9 });
    }

    function buildTileUrl(dimSlug, layer) {
        return `/api/tiles/${dimSlug}/${layer}/{z}/{x}/{y}.webp`;
    }

    function updatePixelatedClass() {
        const el = document.getElementById("mcmaps-canvas");
        if (!el || !map) return;
        const z = map.getZoom();
        el.classList.toggle("pixelated-zoom", z >= 4);
        if (dotNetRef) {
            dotNetRef.invokeMethodAsync("OnZoomChanged", z);
        }
    }

    function syncUrl() {
        if (!map) return;
        const center = latLngToBlock(map.getCenter());
        const z = map.getZoom();
        const params = new URLSearchParams(window.location.search);
        params.set("dim", currentDimSlug);
        params.set("layer", currentLayer);
        params.set("x", center.x);
        params.set("z", center.z);
        params.set("zoom", z);
        window.history.replaceState(null, "", `${window.location.pathname}?${params.toString()}`);
    }

    const LiveTileLayer = L.TileLayer.extend({
        createTile: function (coords, done) {
            const tile = L.TileLayer.prototype.createTile.call(this, coords, done);
            const z = this._getZoomForUrl();
            tile.dataset.tileCoord = `${z}/${coords.x}/${coords.y}`;
            return tile;
        }
    });

    async function init(elementId, blazorRef, initialDimSlug, initialLayer, initialX, initialZ, initialZoom) {
        dotNetRef = blazorRef;
        currentDimSlug = initialDimSlug || "overworld";
        currentLayer = initialLayer || "surface";

        map = L.map(elementId, {
            crs: MinecraftCRS,
            center: blockToLatLng(initialX || 0, initialZ || 0),
            zoom: initialZoom ?? 4,
            minZoom: 0,
            maxZoom: 8,
            zoomControl: false,
            attributionControl: false,
            wheelPxPerZoomLevel: 90
        });

        tileLayer = new LiveTileLayer(buildTileUrl(currentDimSlug, currentLayer), {
            minZoom: 0,
            maxNativeZoom: 4,
            maxZoom: 8,
            tileSize: 256,
            noWrap: true,
            errorTileUrl: "data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"
        }).addTo(map);

        gridLayer = createBlockGridLayer().addTo(map);

        map.on("zoomend", () => {
            updatePixelatedClass();
            syncUrl();
        });

        map.on("moveend", syncUrl);

        map.on("dragstart", () => {
            if (followingUuid) {
                followingUuid = null;
                dotNetRef?.invokeMethodAsync("OnFollowCleared");
            }
        });

        map.on("mousemove", (e) => {
            const now = performance.now();
            if (now - lastInspectAt < 75) return;
            lastInspectAt = now;
            const b = latLngToBlock(e.latlng);
            dotNetRef?.invokeMethodAsync("OnCursorMoved", b.x, b.z);
        });

        map.on("click", (e) => {
            const b = latLngToBlock(e.latlng);
            if (measureMode) {
                addMeasurePoint(b.x, b.z);
            } else {
                dotNetRef?.invokeMethodAsync("OnMapClicked", b.x, b.z);
            }
        });

        map.on("contextmenu", (e) => {
            e.originalEvent.preventDefault();
            const b = latLngToBlock(e.latlng);
            dotNetRef?.invokeMethodAsync("OnContextMenu", b.x, b.z, e.originalEvent.clientX, e.originalEvent.clientY);
        });

        updatePixelatedClass();
        await startSignalR();
    }

    async function startSignalR() {
        if (typeof signalR === "undefined") return;
        hubConnection = new signalR.HubConnectionBuilder()
            .withUrl("/hubs/map")
            .withAutomaticReconnect()
            .build();

        hubConnection.on("TileUpdated", (notif) => {
            const dimSlug = normalizeSlug(notif.dimension);
            if (dimSlug !== currentDimSlug || notif.layer !== currentLayer || !tileLayer) return;

            // Hot-swap matching visible tiles (including previously-empty 204 tiles!) without flickering
            const targetKey = `${notif.zoom}/${notif.tileX}/${notif.tileZ}`;
            const freshUrl = `/api/tiles/${dimSlug}/${notif.layer}/${notif.zoom}/${notif.tileX}/${notif.tileZ}.webp?v=${notif.version}`;
            const imgs = document.querySelectorAll("#mcmaps-canvas img.leaflet-tile");
            for (const img of imgs) {
                if (img.dataset.tileCoord === targetKey) {
                    img.src = freshUrl;
                }
            }
        });

        hubConnection.on("PlayersUpdated", (players) => {
            renderPlayers(players);
            dotNetRef?.invokeMethodAsync("OnPlayersUpdated", players);
        });

        hubConnection.on("WorldStatusUpdated", (status) => {
            dotNetRef?.invokeMethodAsync("OnWorldStatusUpdated", status);
        });

        hubConnection.on("PinChanged", () => {
            dotNetRef?.invokeMethodAsync("OnPinsChanged");
        });

        try {
            await hubConnection.start();
        } catch (err) {
            console.warn("SignalR connection failed:", err);
        }
    }

    function normalizeSlug(dim) {
        if (!dim) return "overworld";
        const d = dim.toLowerCase();
        if (d.includes("nether")) return "the_nether";
        if (d.includes("end")) return "the_end";
        return "overworld";
    }

    function setDimensionAndLayer(dimSlug, layer) {
        currentDimSlug = dimSlug;
        currentLayer = layer;
        if (tileLayer) {
            tileLayer.setUrl(buildTileUrl(currentDimSlug, currentLayer));
        }
        syncUrl();
    }

    function flyTo(x, z, zoom) {
        if (!map) return;
        map.flyTo(blockToLatLng(x, z), zoom ?? Math.max(map.getZoom(), 5), { duration: 0.65 });
    }

    function zoomIn() { map?.zoomIn(); }
    function zoomOut() { map?.zoomOut(); }

    function setFollowPlayer(uuid) {
        followingUuid = uuid;
    }

    function renderPlayers(players) {
        if (!map) return;
        const activeIds = new Set();

        for (const p of players) {
            if (normalizeSlug(p.dimension) !== currentDimSlug) continue;
            activeIds.add(p.uuid);
            const pos = blockToLatLng(p.x, p.z);
            const rotation = (p.yaw || 0) + 180;

            if (playerMarkers.has(p.uuid)) {
                const m = playerMarkers.get(p.uuid);
                m.setLatLng(pos);
                const arrow = m.getElement()?.querySelector(".mc-player-arrow");
                if (arrow) arrow.style.transform = `rotate(${rotation}deg)`;
            } else {
                const icon = L.divIcon({
                    className: "",
                    html: `<div class="mc-player-marker">
                        <div class="mc-player-arrow" style="transform: rotate(${rotation}deg)">▲</div>
                        <div class="mc-player-label">${escapeHtml(p.name)}</div>
                    </div>`
                });
                const marker = L.marker(pos, { icon, zIndexOffset: 800 }).addTo(map);
                marker.on("click", () => {
                    followingUuid = p.uuid;
                    map.flyTo(pos, Math.max(map.getZoom(), 5), { duration: 0.4 });
                    dotNetRef?.invokeMethodAsync("OnPlayerMarkerClicked", p.uuid);
                });
                playerMarkers.set(p.uuid, marker);
            }

            if (followingUuid === p.uuid) {
                map.panTo(pos, { animate: true, duration: 0.4 });
            }
        }

        for (const [id, marker] of playerMarkers.entries()) {
            if (!activeIds.has(id)) {
                map.removeLayer(marker);
                playerMarkers.delete(id);
            }
        }
    }

    function renderPins(pins) {
        if (!map) return;
        for (const marker of pinMarkers.values()) {
            map.removeLayer(marker);
        }
        pinMarkers.clear();

        for (const pin of pins) {
            if (normalizeSlug(pin.dimension) !== currentDimSlug) continue;
            const icon = L.divIcon({
                className: "",
                html: `<div class="mc-pin-marker">
                    <div class="mc-pin-drop" style="background: ${pin.color || '#EA4335'}"></div>
                    <div class="mc-pin-label">${escapeHtml(pin.name)}</div>
                </div>`
            });
            const m = L.marker(blockToLatLng(pin.x, pin.z), { icon, zIndexOffset: 500 }).addTo(map);
            m.on("click", () => {
                dotNetRef?.invokeMethodAsync("OnPinClicked", pin.id);
            });
            pinMarkers.set(pin.id, m);
        }
    }

    function setMeasureMode(enabled, startX, startZ) {
        measureMode = enabled;
        clearMeasure();
        if (enabled && typeof startX === "number" && typeof startZ === "number") {
            addMeasurePoint(startX, startZ);
        }
    }

    function addMeasurePoint(x, z) {
        measurePoints.push({ x, z, ll: blockToLatLng(x, z) });
        if (measureLine) map.removeLayer(measureLine);
        if (measureTooltip) map.removeLayer(measureTooltip);

        const latlngs = measurePoints.map(p => p.ll);
        measureLine = L.polyline(latlngs, {
            color: "#4285F4",
            weight: 3,
            dashArray: "8, 6"
        }).addTo(map);

        let totalBlocks = 0;
        for (let i = 1; i < measurePoints.length; i++) {
            const dx = measurePoints[i].x - measurePoints[i - 1].x;
            const dz = measurePoints[i].z - measurePoints[i - 1].z;
            totalBlocks += Math.sqrt(dx * dx + dz * dz);
        }

        const last = measurePoints[measurePoints.length - 1];
        const walkSec = Math.round(totalBlocks / 4.317);
        const elytraSec = Math.round(totalBlocks / 30.0);
        const label = measurePoints.length === 1
            ? `Start (${last.x}, ${last.z}) — click another point`
            : `${Math.round(totalBlocks)} blocks • ~${walkSec}s walk • ~${elytraSec}s elytra`;

        measureTooltip = L.marker(last.ll, {
            interactive: false,
            icon: L.divIcon({
                className: "",
                html: `<div class="mc-measure-badge">${label}</div>`
            })
        }).addTo(map);
    }

    function clearMeasure() {
        measurePoints = [];
        if (measureLine) { map.removeLayer(measureLine); measureLine = null; }
        if (measureTooltip) { map.removeLayer(measureTooltip); measureTooltip = null; }
    }

    async function copyText(text) {
        try {
            await navigator.clipboard.writeText(text);
            return true;
        } catch {
            return false;
        }
    }

    function getCurrentUrl() {
        return window.location.href;
    }

    function getCenter() {
        if (!map) return { x: 0, z: 0 };
        return latLngToBlock(map.getCenter());
    }

    function escapeHtml(str) {
        return (str || "").replace(/[&<>"']/g, m => ({
            "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;"
        })[m]);
    }

    return {
        init,
        setDimensionAndLayer,
        flyTo,
        zoomIn,
        zoomOut,
        setFollowPlayer,
        renderPlayers,
        renderPins,
        setMeasureMode,
        copyText,
        getCurrentUrl,
        getCenter
    };
})();
