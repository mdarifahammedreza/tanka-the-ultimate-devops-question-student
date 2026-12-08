#!/bin/bash
# Bootstraps the HA profile. Order matters: mongos only serves once the config RS is initiated,
# so each replica set is initiated directly, then shards are registered through mongos.
set -euo pipefail

wait_for() { until mongosh --quiet --host "$1" --eval 'db.adminCommand("ping").ok' >/dev/null 2>&1; do sleep 2; done; }

init_rs() { # host:port rs-name [configsvr]
  wait_for "$1"
  mongosh --quiet --host "$1" --eval "
    try { rs.status(); print('$2 already initiated') }
    catch (e) { rs.initiate({_id: '$2', configsvr: ${3:-false}, members: [{_id: 0, host: '$1'}]}) }"
}

init_rs mongo-cfg:27019 cfgrs true
init_rs mongo-shard1:27018 shard1rs
init_rs mongo-shard2:27018 shard2rs

wait_for mongos:27017
mongosh --quiet --host mongos:27017 --eval '
  sh.addShard("shard1rs/mongo-shard1:27018");
  sh.addShard("shard2rs/mongo-shard2:27018");
  sh.enableSharding("notify");
  sh.shardCollection("notify.deliveries", { merchant_id: "hashed" });
  print("shards: " + db.getSiblingDB("config").shards.countDocuments());'
