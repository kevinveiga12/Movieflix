#!/usr/bin/env bash
# Mede a resolução REAL de candidatos a fonte aberta, com ffprobe direto na URL.
# Não confia no nome do arquivo. Só imprime o que o decodificador devolveu.
set -u
UA='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'

probe() {
  local nome="$1" url="$2"
  local out
  out=$(timeout 45 ffprobe -v error -select_streams v:0 \
        -show_entries stream=codec_name,width,height,bit_rate \
        -of csv=p=0 -user_agent "$UA" "$url" 2>&1)
  if [ -z "$out" ] || echo "$out" | grep -qi 'error\|invalid\|not found\|404'; then
    printf '%-34s FAIL  %s\n' "$nome" "$(echo "$out" | head -1 | cut -c1-70)"
  else
    printf '%-34s OK    %s\n' "$nome" "$out"
  fi
}

probe "sintel-1080"        "https://download.blender.org/durian/trailer/sintel_trailer-1080p.mp4"
probe "sintel-2048"        "https://download.blender.org/durian/movies/sintel-2048-surround.mp4"
probe "bbb-1080"           "https://download.blender.org/peach/trailer/trailer_1080p.mov"
probe "bbb-4k"             "https://download.blender.org/peach/trailer/trailer_400p.ogg"
probe "tos-720"            "https://download.blender.org/demo/movies/ToS/tears_of_steel_720p.mov"
probe "tos-1080"           "https://download.blender.org/demo/movies/ToS/tears_of_steel_1080p.mov"
probe "cosmos-1080"        "https://download.blender.org/demo/movies/Third_Act/Cosmos_Laundromat_-_First_Cycle_-_1080p.mp4"
probe "spring-1080"        "https://download.blender.org/demo/movies/spring/spring_1080p.mp4"
probe "agent327-1080"      "https://download.blender.org/demo/movies/Agent327/agent327_1080p.mp4"
probe "caminandes3-1080"   "https://download.blender.org/demo/movies/Caminandes_3_Llamigos/caminandes_3_llamigos_1080p.mp4"
probe "coffeerun-1080"     "https://download.blender.org/demo/movies/CoffeeRun/coffee_run_1080p.mp4"
probe "spritefright-1080"  "https://download.blender.org/demo/movies/SpriteFright/sprite_fright_1080p.mp4"
probe "charge-1080"        "https://download.blender.org/demo/movies/Charge/charge_1080p.mp4"
probe "wingit-1080"        "https://download.blender.org/demo/movies/WingIt/wing_it_1080p.mp4"
