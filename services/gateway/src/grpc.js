import grpc from '@grpc/grpc-js';
import protoLoader from '@grpc/proto-loader';
import path from 'node:path';

const LOADER_OPTS = { keepCase: true, longs: Number, enums: String, defaults: true, oneofs: true };

const SERVICES = {
  user: ['fintech/user/v1/user.proto', 'fintech.user.v1', 'UserService'],
  wallet: ['fintech/wallet/v1/wallet.proto', 'fintech.wallet.v1', 'WalletService'],
  payment: ['fintech/payment/v1/payment.proto', 'fintech.payment.v1', 'PaymentService'],
  notify: ['fintech/notify/v1/notify.proto', 'fintech.notify.v1', 'NotifyService'],
  fraud: ['fintech/fraud/v1/fraud.proto', 'fintech.fraud.v1', 'FraudService'],
};

function loadService([file, pkg, name], protoDir) {
  const def = protoLoader.loadSync(path.join(protoDir, file), { ...LOADER_OPTS, includeDirs: [protoDir] });
  const ns = pkg.split('.').reduce((o, k) => o[k], grpc.loadPackageDefinition(def));
  return ns[name];
}

function loadHealth() {
  const file = new URL('./health.proto', import.meta.url).pathname;
  const def = protoLoader.loadSync(file, LOADER_OPTS);
  return grpc.loadPackageDefinition(def).grpc.health.v1.Health;
}

function metadataFor(config, requestId) {
  const md = new grpc.Metadata();
  md.set('x-request-id', requestId);
  md.set('x-internal-token', config.internalToken);
  return md;
}

// Backends hides the generated clients behind one promise-based call(), which tests replace with a fake.
export function createBackends(config) {
  const creds = grpc.credentials.createInsecure();
  const clients = {};
  const healthClients = {};
  const Health = loadHealth();
  for (const [key, spec] of Object.entries(SERVICES)) {
    const Client = loadService(spec, config.protoDir);
    clients[key] = new Client(config.addrs[key], creds);
    healthClients[key] = new Health(config.addrs[key], creds);
  }

  const deadline = () => new Date(Date.now() + config.grpcTimeoutMs);

  function call(service, method, request, { requestId }) {
    return new Promise((resolve, reject) => {
      clients[service][method](request, metadataFor(config, requestId), { deadline: deadline() }, (err, res) =>
        err ? reject(err) : resolve(res),
      );
    });
  }

  function health(service) {
    return new Promise((resolve) => {
      const opts = { deadline: new Date(Date.now() + 2000) };
      healthClients[service].Check({ service: '' }, opts, (err, res) => {
        resolve(!err && res.status === 'SERVING');
      });
    });
  }

  async function checkAll() {
    const names = Object.keys(clients);
    const results = await Promise.all(names.map(health));
    return Object.fromEntries(names.map((n, i) => [n, results[i]]));
  }

  function close() {
    for (const c of [...Object.values(clients), ...Object.values(healthClients)]) c.close();
  }

  return { call, checkAll, close };
}
