# Deployment

## Kubernetes

The manifests are in `infrastructure/kubernetes`. `base` contains the services and the dashboard. `local` adds single-node
PostgreSQL, Kafka and Redis for a test cluster. On every push, CI deploys them to a temporary
[kind](https://kind.sigs.k8s.io) cluster, places orders through the ingress and runs the browser tests. That cluster has one
node and one replica per service. They have **not** been deployed to a cloud cluster or tested with several replicas.

```shell
docker compose build
# kind only: load the images into the cluster
for name in api-gateway identity-service catalog-service inventory-service order-service fulfillment-service frontend; do
  kind load docker-image "fulfillops/$name:local"
done
kubectl create namespace fulfillops
cp infrastructure/kubernetes/secret.template.yaml infrastructure/kubernetes/secret.yaml   # then edit the values
kubectl apply -f infrastructure/kubernetes/secret.yaml
kubectl apply -k infrastructure/kubernetes/local
kubectl -n fulfillops rollout status deployment/api-gateway
kubectl -n fulfillops port-forward service/frontend 3000:80
```

A port-forward reaches only the dashboard files, not `/api`. Use an nginx ingress controller and open
http://fulfillops.localhost for the full application.

## Cloud

A possible setup on AWS. The same structure works with the managed services of Azure or Google Cloud.

| Part | Managed service | What to change |
|---|---|---|
| Containers | EKS with images in ECR | Set the image names in a kustomize overlay |
| PostgreSQL | RDS, Multi-AZ | `DB_HOST`. Create one database and one login per service |
| Kafka | MSK, three brokers | `KAFKA_BOOTSTRAP_SERVERS`, replication factor 3, `min.insync.replicas=2`, TLS and authentication |
| Redis | ElastiCache | `REDIS_HOST`. Losing it only costs speed and rate limiting |
| Secrets | Secrets Manager with External Secrets | Replaces `secret.template.yaml` |
| Entry point | ALB with TLS | The proxy must overwrite `X-Forwarded-For` |

Before production use:

1. Set `JWT_PRIVATE_KEY`. Without it every identity replica signs with its own temporary key.
2. Set `SEED_DEMO_DATA=false` and create the first administrator in the database.
3. Encrypt traffic to PostgreSQL, Kafka and Redis.
4. Send logs and metrics to a central system and connect the alerts to an on-call channel.
5. Use the regular Kafka image. `kafka-native` is meant for development.
6. Run the load tests in the target environment. The figures in this repository come from one laptop.
