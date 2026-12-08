// Bootstraps the HA profile: config RS, two shard RSs, then shards notify.deliveries on hashed merchant_id.
function initRS(host, id, configsvr) {
  const conn = new Mongo(host);
  try {
    conn.getDB("admin").runCommand({ replSetInitiate: { _id: id, configsvr: !!configsvr, members: [{ _id: 0, host }] } });
  } catch (e) { print(`${id}: ${e}`); }
}
initRS("mongo-cfg:27019", "cfgrs", true);
initRS("mongo-shard1:27018", "shard1rs");
initRS("mongo-shard2:27018", "shard2rs");

let ready = false;
for (let i = 0; i < 60 && !ready; i++) {
  try {
    sh.addShard("shard1rs/mongo-shard1:27018");
    sh.addShard("shard2rs/mongo-shard2:27018");
    ready = true;
  } catch (e) { print(`waiting for shards: ${e}`); sleep(2000); }
}
sh.enableSharding("notify");
sh.shardCollection("notify.deliveries", { merchant_id: "hashed" });
printjson(sh.status());
