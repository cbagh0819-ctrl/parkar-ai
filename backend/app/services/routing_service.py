from __future__ import annotations

import os
import time
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional, Tuple

import httpx

from .parking_service import VEHICLE_COMPAT_MAP, haversine_meters, initial_bearing_deg

MAIN_HIGHWAY_TYPES = {"trunk", "primary", "secondary", "tertiary", "trunk_link", "primary_link", "secondary_link"}
SIDE_LANE_TYPES = {"residential", "unclassified", "service", "living_street", "tertiary_link"}
_geocode_cache: Dict[str, Tuple[str, str]] = {}
_route_cache: Dict[str, Tuple[float, Dict[str, Any]]] = {}
ROUTE_CACHE_TTL_S = 45.0


def get_google_routes_key() -> str:
    return os.getenv("GOOGLE_ROUTES_API_KEY", "").strip()


def get_osrm_base_url() -> str:
    return os.getenv("OSRM_BASE_URL", "").strip().rstrip("/")


def _decode_encoded_polyline(encoded: str) -> List[List[float]]:
    coords: List[List[float]] = []
    idx = 0
    lat = 0
    lng = 0
    n = len(encoded)
    while idx < n:
        shift = 0
        res = 0
        while True:
            b = ord(encoded[idx]) - 63
            idx += 1
            res |= (b & 0x1F) << shift
            shift += 5
            if b < 0x20 or idx >= n:
                break
        dlat = ~(res >> 1) if (res & 1) else (res >> 1)
        lat += dlat

        shift = 0
        res = 0
        while True:
            b = ord(encoded[idx]) - 63
            idx += 1
            res |= (b & 0x1F) << shift
            shift += 5
            if b < 0x20 or idx >= n:
                break
        dlng = ~(res >> 1) if (res & 1) else (res >> 1)
        lng += dlng
        coords.append([lat / 1e5, lng / 1e5])
    return coords


def _parse_google_duration_seconds(raw: str) -> int:
    s = raw.strip()
    if s.endswith("s"):
        s = s[:-1]
    try:
        return max(1, int(round(float(s))))
    except Exception:
        return 60


def _google_travel_mode_for_vehicle(vehicle_category: str) -> str:
    norm = VEHICLE_COMPAT_MAP.get(vehicle_category.upper(), "CAR")
    if norm == "TWO_WHEELER":
        return "TWO_WHEELER"
    if norm == "BICYCLE":
        return "BICYCLE"
    return "DRIVE"


def _locality_names(lat: float, lng: float) -> Tuple[str, str]:
    grid_key = f"{round(lat, 2)}_{round(lng, 2)}"
    if grid_key in _geocode_cache:
        return _geocode_cache[grid_key]

    locality = f"Area ({lat:.3f}, {lng:.3f})"
    city_name = "Live Region"
    try:
        r = httpx.get(
            f"https://nominatim.openstreetmap.org/reverse?lat={lat}&lon={lng}&format=json",
            headers={"User-Agent": "PARKAR-AI/3.0", "Accept": "application/json"},
            timeout=6.0,
        )
        if r.status_code == 200:
            addr = r.json().get("address", {})
            sub = addr.get("suburb") or addr.get("neighbourhood") or addr.get("town") or addr.get("village") or addr.get("city_district")
            city = addr.get("city") or addr.get("town") or addr.get("state_district") or addr.get("county") or "Live City"
            locality = str(sub or city)
            city_name = str(city)
    except Exception:
        pass

    _geocode_cache[grid_key] = (city_name, locality)
    return city_name, locality


def _fetch_osm_elements(lat: float, lng: float, radius_deg: float) -> List[Dict[str, Any]]:
    d = max(0.003, min(0.012, radius_deg))
    bbox = f"{lng - d},{lat - d},{lng + d},{lat + d}"
    try:
        r = httpx.get(
            f"https://api.openstreetmap.org/api/0.6/map.json?bbox={bbox}",
            headers={"User-Agent": "PARKAR-AI/3.0", "Accept": "application/json"},
            timeout=12.0,
        )
        if r.status_code == 200:
            return r.json().get("elements", [])
    except Exception:
        pass

    q = f'[out:json][timeout:10];(way["highway"](around:700,{lat},{lng});node["amenity"="parking"](around:900,{lat},{lng}););out body;>;out skel qt;'
    for url in (
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        "https://overpass-api.de/api/interpreter",
    ):
        try:
            r = httpx.post(url, data={"data": q}, headers={"User-Agent": "PARKAR-AI/3.0"}, timeout=10.0)
            if r.status_code == 200:
                return r.json().get("elements", [])
        except Exception:
            continue
    return []


def discover_osm_streets_and_candidates(lat: float, lng: float, radius_deg: float = 0.0065) -> Dict[str, Any]:
    """OpenStreetMap street geometry & side-lane parser (marks unverified candidates honestly)."""
    city_name, locality = _locality_names(lat, lng)
    city_id = "".join(ch for ch in city_name.lower() if ch.isalnum()) or "live_city"
    corridor = locality

    elements = _fetch_osm_elements(lat, lng, radius_deg)
    nodes: Dict[int, Tuple[float, float]] = {}
    highways: List[Dict[str, Any]] = []
    explicit_parking: List[Dict[str, Any]] = []

    for el in elements:
        etype = el.get("type")
        if etype == "node" and "lat" in el and "lon" in el:
            nodes[int(el["id"])] = (float(el["lat"]), float(el["lon"]))
            if el.get("tags", {}).get("amenity") == "parking":
                explicit_parking.append(el)
        elif etype == "way":
            tags = el.get("tags", {})
            if tags.get("highway"):
                highways.append(el)
            elif tags.get("amenity") == "parking":
                explicit_parking.append(el)

    road_segments: List[Dict[str, Any]] = []
    main_node_ids = set()
    side_ways: List[Tuple[Dict[str, Any], List[int], List[Tuple[float, float]]]] = []

    for w in highways:
        hw = w.get("tags", {}).get("highway", "")
        if hw not in MAIN_HIGHWAY_TYPES and hw not in SIDE_LANE_TYPES:
            continue
        nd_ids = [int(nid) for nid in w.get("nodes", []) if int(nid) in nodes]
        pts = [nodes[nid] for nid in nd_ids]
        if len(pts) < 2:
            continue
        is_main = hw in MAIN_HIGHWAY_TYPES
        if is_main:
            main_node_ids.update(nd_ids)
        else:
            side_ways.append((w, nd_ids, pts))

        seg_name = w.get("tags", {}).get("name") or ("Main Road" if is_main else f"{corridor} Side Street")
        road_segments.append(
            {
                "id": f"osm_way_{w['id']}",
                "city_id": city_id,
                "name": seg_name,
                "is_main_road": is_main,
                "points": [[pt[0], pt[1]] for pt in pts],
            }
        )

    entrances: List[Dict[str, Any]] = []
    zones: List[Dict[str, Any]] = []

    for idx, pnode in enumerate(explicit_parking[:6]):
        if pnode.get("type") == "node":
            plat, plng = float(pnode["lat"]), float(pnode["lon"])
        else:
            nds = [nodes[int(nid)] for nid in pnode.get("nodes", []) if int(nid) in nodes]
            if not nds:
                continue
            plat = sum(pt[0] for pt in nds) / len(nds)
            plng = sum(pt[1] for pt in nds) / len(nds)

        tags = pnode.get("tags", {})
        pname = tags.get("name") or f"{corridor} Public Parking Bay #{idx + 1}"
        access = str(tags.get("access", "yes")).lower()
        is_private = access in ("private", "no")
        ent_id = f"osm_ent_lot_{pnode['id']}"
        zone_id = f"osm_pkt_lot_{pnode['id']}"
        brg = initial_bearing_deg(lat, lng, plat, plng)
        cap_raw = tags.get("capacity")
        cap = int(cap_raw) if cap_raw and str(cap_raw).isdigit() else None

        entrances.append(
            {
                "id": ent_id,
                "city_id": city_id,
                "corridor": corridor,
                "name": f"{pname} Entrance",
                "lat": plat,
                "lng": plng,
                "heading_deg": round(brg, 1),
                "lane_width_m": 6.0,
                "description": f"OpenStreetMap mapped parking (access={access}); verify posted curb signs.",
                "is_demo_data": False,
            }
        )
        zones.append(
            {
                "id": zone_id,
                "entrance_id": ent_id,
                "city_id": city_id,
                "corridor": corridor,
                "name": pname,
                "lat": plat,
                "lng": plng,
                "walk_back_minutes": max(1, int(round(haversine_meters(lat, lng, plat, plng) / 80.0))),
                "total_capacity": cap,
                "is_explicit_no_parking": is_private,
                "allowed_vehicles": ["CAR", "TWO_WHEELER", "BICYCLE"],
                "data_source": "OSM_MAPPED_UNVERIFIED",
                "fee_label": "Paid" if tags.get("fee") == "yes" else "Check On-Site Sign",
                "has_lighting_cctv": str(tags.get("lit", "")).lower() == "yes",
                "is_demo_fixture": False,
            }
        )

    scored_side: List[Tuple[float, Dict[str, Any], List[int], List[Tuple[float, float]]]] = []
    for w, nd_ids, pts in side_ways:
        j_idx = next((i for i, nid in enumerate(nd_ids) if nid in main_node_ids), 0)
        j_pt = pts[j_idx]
        scored_side.append((haversine_meters(lat, lng, j_pt[0], j_pt[1]), w, nd_ids, pts))
    scored_side.sort(key=lambda item: item[0])

    for idx, (dist_m, w, nd_ids, pts) in enumerate(scored_side[:8]):
        tags = w.get("tags", {})
        hw = tags.get("highway", "residential")
        j_idx = next((i for i, nid in enumerate(nd_ids) if nid in main_node_ids), 0)
        ent_pt = pts[j_idx]
        next_pt = pts[j_idx + 1] if j_idx + 1 < len(pts) else pts[max(0, j_idx - 1)]
        mid_pt = pts[len(pts) // 2]
        lane_az = initial_bearing_deg(ent_pt[0], ent_pt[1], next_pt[0], next_pt[1]) if ent_pt != next_pt else 0.0
        base_name = tags.get("name") or f"{corridor} {hw.replace('_', ' ').title()} #{idx + 1}"

        width_m = 5.5 if hw == "residential" else (4.5 if hw == "unclassified" else 3.5)
        try:
            if "width" in tags:
                width_m = float(str(tags["width"]).split()[0])
        except Exception:
            pass

        no_park_tag = any(
            str(tags.get(k, "")).lower() in ("no", "no_parking", "no_stopping")
            for k in ("parking:both", "parking:left", "parking:right", "parking:lane:both")
        )
        ent_id = f"osm_ent_{w['id']}"
        zone_id = f"osm_pkt_{w['id']}"
        allowed = ["CAR", "TWO_WHEELER", "BICYCLE"] if width_m >= 4.8 else ["TWO_WHEELER", "BICYCLE"]

        entrances.append(
            {
                "id": ent_id,
                "city_id": city_id,
                "corridor": corridor,
                "name": f"{base_name} Entrance",
                "lat": ent_pt[0],
                "lng": ent_pt[1],
                "heading_deg": round(lane_az, 1),
                "lane_width_m": round(width_m, 1),
                "description": f"OSM {hw} side lane ({int(dist_m)}m away); unverified curb status.",
                "is_demo_data": False,
            }
        )
        zones.append(
            {
                "id": zone_id,
                "entrance_id": ent_id,
                "city_id": city_id,
                "corridor": corridor,
                "name": f"{base_name} Side Curb",
                "lat": mid_pt[0],
                "lng": mid_pt[1],
                "walk_back_minutes": max(1, int(round(dist_m / 85.0))),
                "total_capacity": None,
                "is_explicit_no_parking": no_park_tag,
                "allowed_vehicles": allowed,
                "data_source": "OSM_SIDE_LANE_UNVERIFIED",
                "fee_label": "Unverified — Check Signage",
                "has_lighting_cctv": str(tags.get("lit", "")).lower() == "yes",
                "is_demo_fixture": False,
            }
        )

    return {
        "city": {"id": city_id, "name": city_name, "state": "India", "center_lat": lat, "center_lng": lng, "is_demo_data": False},
        "locality": locality,
        "corridor": corridor,
        "road_segments": road_segments,
        "entrances": entrances,
        "zones": zones,
    }


def _try_google_routes(
    from_lat: float,
    from_lng: float,
    to_lat: float,
    to_lng: float,
    travel_mode: str,
    api_key: str,
) -> Optional[Dict[str, Any]]:
    url = "https://routes.googleapis.com/directions/v2:computeRoutes"
    headers = {
        "Content-Type": "application/json",
        "X-Goog-Api-Key": api_key,
        "X-Goog-FieldMask": (
            "routes.duration,routes.distanceMeters,routes.polyline.encodedPolyline,"
            "routes.legs.steps.navigationInstruction,routes.legs.steps.distanceMeters"
        ),
    }
    body: Dict[str, Any] = {
        "origin": {"location": {"latLng": {"latitude": from_lat, "longitude": from_lng}}},
        "destination": {"location": {"latLng": {"latitude": to_lat, "longitude": to_lng}}},
        "travelMode": travel_mode,
    }
    if travel_mode in ("DRIVE", "TWO_WHEELER"):
        body["routingPreference"] = "TRAFFIC_AWARE"

    r = httpx.post(url, headers=headers, json=body, timeout=9.0)
    if r.status_code != 200:
        return None
    data = r.json()
    routes = data.get("routes", [])
    if not routes:
        return None

    route = routes[0]
    dist_m = int(route.get("distanceMeters", 0))
    dur_s = _parse_google_duration_seconds(str(route.get("duration", "60s")))
    enc = route.get("polyline", {}).get("encodedPolyline", "")
    waypoints = _decode_encoded_polyline(enc) if enc else [[from_lat, from_lng], [to_lat, to_lng]]

    steps_out: List[Dict[str, Any]] = []
    legs = route.get("legs", [])
    if legs:
        for st in legs[0].get("steps", []):
            nav = st.get("navigationInstruction", {})
            inst = str(nav.get("instructions", "")).strip()
            if inst:
                steps_out.append(
                    {
                        "instruction": inst,
                        "maneuver": str(nav.get("maneuver", "MANEUVER_UNSPECIFIED")),
                        "distance_meters": int(st.get("distanceMeters", 0)),
                    }
                )

    turn = steps_out[0]["instruction"] if steps_out else "Follow highlighted Google Routes path"
    notice = None
    if travel_mode in ("TWO_WHEELER", "BICYCLE"):
        notice = f"Google Routes {travel_mode} mode is in regional beta — verify lane turns."

    return {
        "source": "GOOGLE_ROUTES_API_V2",
        "travel_mode": travel_mode,
        "travel_mode_supported": True,
        "mode_notice": notice,
        "distance_meters": dist_m,
        "duration_seconds": dur_s,
        "drive_eta_minutes": max(1, int(round(dur_s / 60.0))),
        "turn_instruction": turn,
        "steps": steps_out,
        "waypoints": waypoints,
        "routing_available": True,
        "is_straight_line_approx": False,
        "computed_at": datetime.now(timezone.utc).isoformat(),
    }


def _try_osrm_route(
    from_lat: float,
    from_lng: float,
    to_lat: float,
    to_lng: float,
    vehicle_category: str,
    requested_mode: str,
) -> Optional[Dict[str, Any]]:
    osrm_base = get_osrm_base_url()
    if not osrm_base:
        return None

    # OSRM profile selection without silently presenting car route as dedicated cycle lane
    norm_v = VEHICLE_COMPAT_MAP.get(vehicle_category.upper(), "CAR")
    profile = "cycling" if norm_v == "BICYCLE" else "driving"
    mode_notice: Optional[str] = None
    mode_supported = True
    if norm_v == "TWO_WHEELER":
        mode_notice = "Using road-network motorbike/car roadway profile (dedicated 2-wheeler alleys may require local discretion)."
    elif norm_v == "BICYCLE":
        mode_notice = "Using OSRM bicycle roadway profile where mapped."

    url = f"{osrm_base}/route/v1/{profile}/{from_lng},{from_lat};{to_lng},{to_lat}?overview=full&geometries=geojson&steps=true"
    try:
        r = httpx.get(url, headers={"User-Agent": "PARKAR-AI/3.0"}, timeout=7.5)
        if r.status_code != 200 and profile == "cycling":
            # Explicit notice rather than silent downgrade
            mode_supported = False
            mode_notice = "Dedicated cycle routing unavailable in this area — showing road-network fallback."
            url = f"{osrm_base}/route/v1/driving/{from_lng},{from_lat};{to_lng},{to_lat}?overview=full&geometries=geojson&steps=true"
            r = httpx.get(url, headers={"User-Agent": "PARKAR-AI/3.0"}, timeout=7.5)

        if r.status_code == 200:
            data = r.json()
            if data.get("code") == "Ok" and data.get("routes"):
                route = data["routes"][0]
                coords = route.get("geometry", {}).get("coordinates", [])
                waypoints = [[float(c[1]), float(c[0])] for c in coords]
                dist_m = int(round(float(route.get("distance", 0.0))))
                dur_s = max(1, int(round(float(route.get("duration", 60.0)))))
                # Realistic urban average adjustment for bicycle/2W
                if norm_v == "TWO_WHEELER":
                    dur_s = max(30, int(round(dur_s * 0.90)))
                elif norm_v == "BICYCLE" and profile == "driving":
                    dur_s = max(60, int(round(dist_m / 3.8)))

                steps_out: List[Dict[str, Any]] = []
                legs = route.get("legs", [])
                if legs:
                    for st in legs[0].get("steps", []):
                        mod = str(st.get("maneuver", {}).get("modifier", "")).replace("_", " ").strip()
                        mtype = str(st.get("maneuver", {}).get("type", "")).replace("_", " ").strip()
                        st_name = st.get("name") or "Side Lane"
                        inst = f"{mtype.title()} {mod} onto {st_name}".strip() if mod else f"Proceed onto {st_name}"
                        steps_out.append(
                            {
                                "instruction": inst,
                                "maneuver": mtype.upper() or "STRAIGHT",
                                "distance_meters": int(round(float(st.get("distance", 0.0)))),
                            }
                        )

                turn = steps_out[min(1, len(steps_out) - 1)]["instruction"] if steps_out else "Follow mapped street route"
                return {
                    "source": f"CONFIGURED_OSRM_{profile.upper()}",
                    "travel_mode": requested_mode,
                    "travel_mode_supported": mode_supported,
                    "mode_notice": mode_notice,
                    "distance_meters": dist_m,
                    "duration_seconds": dur_s,
                    "drive_eta_minutes": max(1, int(round(dur_s / 60.0))),
                    "turn_instruction": turn,
                    "steps": steps_out,
                    "waypoints": waypoints,
                    "routing_available": True,
                    "is_straight_line_approx": False,
                    "computed_at": datetime.now(timezone.utc).isoformat(),
                }
    except Exception:
        pass
    return None


def fetch_configured_route(
    from_lat: float,
    from_lng: float,
    to_lat: float,
    to_lng: float,
    vehicle_category: str = "CAR",
) -> Dict[str, Any]:
    """
    Backend route engine with short-lived caching:
    1. Google Routes API v2 (when GOOGLE_ROUTES_API_KEY is configured on backend)
    2. Configured OSRM fallback (driving/cycling profiles, never hiding mode limitations)
    3. Honest labeled straight-line distance fallback (never masqueraded as road route distance).
    """
    req_mode = _google_travel_mode_for_vehicle(vehicle_category)
    cache_key = f"{round(from_lat, 4)}:{round(from_lng, 4)}:{round(to_lat, 4)}:{round(to_lng, 4)}:{req_mode}"
    now_t = time.time()
    cached = _route_cache.get(cache_key)
    if cached and (now_t - cached[0]) < ROUTE_CACHE_TTL_S:
        return cached[1]

    google_key = get_google_routes_key()
    result: Optional[Dict[str, Any]] = None
    fallback_notice: Optional[str] = None

    if google_key:
        try:
            result = _try_google_routes(from_lat, from_lng, to_lat, to_lng, req_mode, google_key)
            if result is None and req_mode != "DRIVE":
                fallback_notice = f"Google Routes {req_mode} unavailable in this region; checking roadway fallback."
        except Exception:
            fallback_notice = "Google Routes API unavailable; using fallback router."

    if result is None:
        result = _try_osrm_route(from_lat, from_lng, to_lat, to_lng, vehicle_category, req_mode)
        if result and fallback_notice and not result.get("mode_notice"):
            result["mode_notice"] = fallback_notice

    if result is None:
        dist_m = int(round(haversine_meters(from_lat, from_lng, to_lat, to_lng)))
        result = {
            "source": "STRAIGHT_LINE_APPROX_FALLBACK",
            "travel_mode": req_mode,
            "travel_mode_supported": False,
            "mode_notice": "Route service unavailable — showing approximate straight-line distance only (not road distance).",
            "distance_meters": dist_m,
            "duration_seconds": None,
            "drive_eta_minutes": None,
            "turn_instruction": f"Approx straight-line ~{dist_m}m (routing service offline)",
            "steps": [],
            "waypoints": [[from_lat, from_lng], [to_lat, to_lng]],
            "routing_available": False,
            "is_straight_line_approx": True,
            "computed_at": datetime.now(timezone.utc).isoformat(),
        }

    _route_cache[cache_key] = (now_t, result)
    return result
