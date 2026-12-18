# Example Backend API Requests (`http://localhost:8000`)

### 1. Health & Runtime Capabilities Check (No Secrets Exposed)
```bash
curl http://localhost:8000/api/v1/health
curl "http://localhost:8000/api/v1/configuration?verify_ai=true"
```

### 2. Automatic Progressive Parking Discovery (`500m -> 2km -> 10km`)
```bash
curl "http://localhost:8000/api/v1/parking/recommendations?lat=21.1424&lng=79.0796&vehicle=CAR&radius_m=2000"
```

### 3. Google Routes API / OSRM Proxy (`CAR`, `BIKE`, `CYCLE`)
```bash
curl -X POST http://localhost:8000/api/v1/routes/compute \
  -H "Content-Type: application/json" \
  -d '{"from_lat":21.1424,"from_lng":79.0796,"zone_id":"pkt_modi_1","vehicle_category":"BIKE"}'
```

### 4. AI Visual Scene Analysis & Sign Recognition (Backend Gemini Vision)
```bash
curl -X POST http://localhost:8000/api/v1/vision/analyze \
  -F "zone_id=pkt_modi_1" \
  -F "consent_given=true" \
  -F "image=@street_bay.jpg"

curl -X POST http://localhost:8000/api/v1/vision/signs \
  -F "zone_id=pkt_modi_1" \
  -F "image=@sign_board.jpg"
```

### 5. Occupancy Prediction (`PREDICTED` Label)
```bash
curl "http://localhost:8000/api/v1/predictions/pkt_modi_1?arrival_minutes=15"
```

### 6. Municipal Admin Rule Update (JWT Protected)
```bash
TOKEN=$(curl -s -X POST http://localhost:8000/api/v1/auth/login -H "Content-Type: application/json" -d '{"email":"admin@parkar.local","password":"admin123"}' | python -c "import sys,json;print(json.load(sys.stdin)['access_token'])")

curl -X POST http://localhost:8000/api/v1/municipal/rules/pkt_modi_1 \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $TOKEN" \
  -d '{"is_legally_verified":true,"is_explicit_no_parking":false,"is_blocked":false,"permitted_start_hour":8,"permitted_end_hour":22,"allowed_vehicles":["CAR","BIKE"],"restrictions":"Approved corridor permit","reason":"Field verification"}'
```
