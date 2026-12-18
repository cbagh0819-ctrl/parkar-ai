import React, { useEffect, useRef, useState } from 'react';
import maplibregl from 'maplibre-gl';
import { EvaluatedZone, GeoPoint } from '../types';

interface InteractiveMapProps {
  userLocation: GeoPoint;
  evaluatedZones: EvaluatedZone[];
  selectedZoneId: string | null;
  routeWaypoints: GeoPoint[];
  onSelectZone: (zoneId: string) => void;
  onMapClickLocation?: (pt: GeoPoint) => void;
  compact?: boolean;
}

const TONE_HEX: Record<string, string> = {
  GREEN: '#B6FF35',
  YELLOW: '#FFD43B',
  RED: '#FF4D4D',
  GREY: '#94A3B8',
};

export const InteractiveMap: React.FC<InteractiveMapProps> = ({
  userLocation,
  evaluatedZones,
  selectedZoneId,
  routeWaypoints,
  onSelectZone,
  onMapClickLocation,
  compact = false,
}) => {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<maplibregl.Map | null>(null);
  const [mapReady, setMapReady] = useState(false);
  const [fallbackMode, setFallbackMode] = useState(false);

  const onSelectRef = useRef(onSelectZone);
  onSelectRef.current = onSelectZone;
  const onMapClickRef = useRef(onMapClickLocation);
  onMapClickRef.current = onMapClickLocation;

  useEffect(() => {
    if (!containerRef.current || fallbackMode) return;
    let map: maplibregl.Map | null = null;
    try {
      map = new maplibregl.Map({
        container: containerRef.current,
        style: 'https://tiles.openfreemap.org/styles/dark',
        center: [userLocation.lng, userLocation.lat],
        zoom: compact ? 15.0 : 14.3,
        attributionControl: false,
      });

      map.on('error', () => {
        // Keep functional even if OpenFreeMap tiles are unreachable
        setFallbackMode(true);
      });

      map.on('load', () => {
        if (!map) return;
        map.addSource('parkar-route', {
          type: 'geojson',
          data: { type: 'FeatureCollection', features: [] },
        });
        map.addLayer({
          id: 'parkar-route-line',
          type: 'line',
          source: 'parkar-route',
          layout: { 'line-cap': 'round', 'line-join': 'round' },
          paint: { 'line-color': '#42A5F5', 'line-width': 5 },
        });

        map.addSource('parkar-zones', {
          type: 'geojson',
          data: { type: 'FeatureCollection', features: [] },
        });
        map.addLayer({
          id: 'parkar-zones-circles',
          type: 'circle',
          source: 'parkar-zones',
          paint: {
            'circle-color': ['get', 'color'],
            'circle-radius': ['get', 'radius'],
            'circle-stroke-color': '#FFFFFF',
            'circle-stroke-width': 2,
          },
        });

        map.addSource('parkar-user', {
          type: 'geojson',
          data: { type: 'FeatureCollection', features: [] },
        });
        map.addLayer({
          id: 'parkar-user-dot',
          type: 'circle',
          source: 'parkar-user',
          paint: {
            'circle-color': '#42A5F5',
            'circle-radius': 8,
            'circle-stroke-color': '#FFFFFF',
            'circle-stroke-width': 3,
          },
        });

        map.on('click', 'parkar-zones-circles', (e) => {
          const id = e.features?.[0]?.properties?.id;
          if (id) onSelectRef.current(id);
        });

        map.on('click', (e) => {
          const hits = map?.queryRenderedFeatures(e.point, { layers: ['parkar-zones-circles'] });
          if (hits && hits.length > 0) return;
          if (onMapClickRef.current) {
            onMapClickRef.current({ lat: e.lngLat.lat, lng: e.lngLat.lng });
          }
        });

        map.on('mouseenter', 'parkar-zones-circles', () => {
          if (map) map.getCanvas().style.cursor = 'pointer';
        });
        map.on('mouseleave', 'parkar-zones-circles', () => {
          if (map) map.getCanvas().style.cursor = '';
        });

        setMapReady(true);
      });

      mapRef.current = map;
    } catch {
      setFallbackMode(true);
    }

    return () => {
      map?.remove();
      mapRef.current = null;
      setMapReady(false);
    };
  }, [fallbackMode]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !mapReady) return;
    map.easeTo({ center: [userLocation.lng, userLocation.lat], duration: 450 });
  }, [userLocation.lat, userLocation.lng, mapReady]);

  useEffect(() => {
    const map = mapRef.current;
    if (!map || !mapReady) return;

    const routeSrc = map.getSource('parkar-route') as maplibregl.GeoJSONSource | undefined;
    if (routeSrc) {
      routeSrc.setData({
        type: 'FeatureCollection',
        features:
          routeWaypoints.length >= 2
            ? [
                {
                  type: 'Feature',
                  properties: {},
                  geometry: {
                    type: 'LineString',
                    coordinates: routeWaypoints.map((p) => [p.lng, p.lat]),
                  },
                },
              ]
            : [],
      });
    }

    const zSrc = map.getSource('parkar-zones') as maplibregl.GeoJSONSource | undefined;
    if (zSrc) {
      zSrc.setData({
        type: 'FeatureCollection',
        features: evaluatedZones.map((item) => ({
          type: 'Feature',
          properties: {
            id: item.zone.id,
            color: TONE_HEX[item.markerTone] ?? '#94A3B8',
            radius: item.zone.id === selectedZoneId ? 11 : 8,
          },
          geometry: {
            type: 'Point',
            coordinates: [item.zone.lng, item.zone.lat],
          },
        })),
      });
    }

    const uSrc = map.getSource('parkar-user') as maplibregl.GeoJSONSource | undefined;
    if (uSrc) {
      uSrc.setData({
        type: 'FeatureCollection',
        features: [
          {
            type: 'Feature',
            properties: {},
            geometry: {
              type: 'Point',
              coordinates: [userLocation.lng, userLocation.lat],
            },
          },
        ],
      });
    }
  }, [userLocation, evaluatedZones, selectedZoneId, routeWaypoints, mapReady]);

  if (fallbackMode) {
    // Crisp SVG Nagpur Corridor Grid Fallback if WebGL/OpenFreeMap fails
    const minLat = userLocation.lat - 0.012;
    const maxLat = userLocation.lat + 0.012;
    const minLng = userLocation.lng - 0.012;
    const maxLng = userLocation.lng + 0.012;
    const toXY = (p: GeoPoint) => ({
      x: ((p.lng - minLng) / (maxLng - minLng)) * 100,
      y: (1 - (p.lat - minLat) / (maxLat - minLat)) * 100,
    });
    const uxy = toXY(userLocation);
    const polyPts = routeWaypoints.map((p) => {
      const c = toXY(p);
      return `${c.x},${c.y}`;
    }).join(' ');

    return (
      <div className="relative h-full w-full overflow-hidden bg-[#08121E]">
        <svg viewBox="0 0 100 100" preserveAspectRatio="none" className="h-full w-full">
          {[15, 30, 50, 70, 85].map((g) => (
            <g key={g}>
              <line x1={g} y1={0} x2={g} y2={100} stroke="#172A40" strokeWidth="0.4" />
              <line x1={0} y1={g} x2={100} y2={g} stroke="#172A40" strokeWidth="0.4" />
            </g>
          ))}
          {routeWaypoints.length >= 2 && (
            <polyline fill="none" stroke="#42A5F5" strokeWidth="1.5" strokeLinecap="round" points={polyPts} />
          )}
          {evaluatedZones.map((item) => {
            const c = toXY({ lat: item.zone.lat, lng: item.zone.lng });
            if (c.x < 0 || c.x > 100 || c.y < 0 || c.y > 100) return null;
            return (
              <circle
                key={item.zone.id}
                cx={c.x}
                cy={c.y}
                r={item.zone.id === selectedZoneId ? 2.6 : 1.9}
                fill={TONE_HEX[item.markerTone]}
                stroke="#FFFFFF"
                strokeWidth="0.5"
                className="cursor-pointer"
                onClick={() => onSelectZone(item.zone.id)}
              />
            );
          })}
          <circle cx={uxy.x} cy={uxy.y} r="2.3" fill="#42A5F5" stroke="#FFFFFF" strokeWidth="0.8" />
        </svg>
        <div className="pointer-events-none absolute left-2 top-2 rounded bg-[#0B1420]/90 px-2 py-0.5 text-[10px] font-semibold text-[#FFD43B]">
          Vector Grid Fallback
        </div>
      </div>
    );
  }

  return (
    <div className="relative h-full w-full bg-[#0B1420]">
      <div ref={containerRef} className="h-full w-full bg-[#0B1420]" />
      <button
        type="button"
        onClick={() => setFallbackMode(true)}
        className="absolute right-2 top-2 z-10 rounded-md border border-[#1F3A56] bg-[#0B1420]/85 px-2 py-0.5 text-[10px] font-semibold text-[#A5B1BE] hover:text-white"
        title="Switch between OSM Vector Map and Vector Grid"
      >
        OSM Dark
      </button>
    </div>
  );
};
