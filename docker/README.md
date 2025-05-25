# Docker Deployment for Food Delivery System

This directory contains all Docker-related files for containerized deployment of the Food Delivery System.

## Files Overview

- **`docker-compose.yml`**: Defines all services (Master, Workers, Reducers) with proper networking
- **`Dockerfile`**: Container image definition for the Java services
- **`.dockerignore`**: Excludes unnecessary files from Docker build context
- **`config-docker.properties`**: Configuration file optimized for Docker deployment

## Quick Start

From the project root directory:

```bash
# Setup and start all services with tmux session
./start-distributed.sh docker setup

# Or manually start containers
cd docker
docker-compose up -d
```

## Architecture

The Docker deployment creates the following services:

### Master Server
- **Container**: `food-delivery-master`
- **Port**: 8080
- **IP**: 172.20.0.10
- **Role**: Coordinates operations and manages worker/reducer nodes

### Worker Nodes
- **worker1**: Port 8090, IP 172.20.0.11
- **worker2**: Port 8091, IP 172.20.0.12  
- **worker3**: Port 8092, IP 172.20.0.13
- **Role**: Process data and handle client requests

### Reducer Nodes
- **reducer1**: Port 8095, IP 172.20.0.21
- **reducer2**: Port 8096, IP 172.20.0.22
- **Role**: Aggregate results from worker nodes

## Network Configuration

All containers run on a custom bridge network `food-delivery-net` with subnet `172.20.0.0/16`, ensuring proper inter-service communication.

## Using the Setup Script

The recommended way to manage Docker deployment is through the main setup script:

```bash
# From project root
./start-distributed.sh docker setup     # Build, start, and attach to tmux
./start-distributed.sh docker status    # Check container status
./start-distributed.sh docker logs      # View all logs
./start-distributed.sh docker logs master  # View specific service logs
./start-distributed.sh docker shell worker1  # Open shell in container
./start-distributed.sh docker monitor   # Monitor resource usage
./start-distributed.sh docker stop      # Stop all containers
./start-distributed.sh docker clean     # Remove containers and images
```

## Manual Docker Commands

If you prefer manual control:

### Build and Start
```bash
cd docker
docker-compose build
docker-compose up -d
```

### Check Status
```bash
docker-compose ps
```

### View Logs
```bash
# All services
docker-compose logs -f

# Specific service
docker-compose logs -f master
docker-compose logs -f worker1
```

### Stop Services
```bash
docker-compose stop
```

### Clean Up
```bash
docker-compose down --remove-orphans --volumes
```

## Configuration

The `config-docker.properties` file contains Docker-optimized settings:
- Network addresses pointing to container IPs
- Appropriate timeouts for containerized environment
- Resource allocation settings

## Troubleshooting

### Container Issues
```bash
# Check container status
docker-compose ps

# View container logs
docker-compose logs [service-name]

# Restart specific service
docker-compose restart [service-name]

# Access container shell
docker-compose exec [service-name] /bin/bash
```

### Network Issues
```bash
# Inspect network
docker network ls
docker network inspect docker_food-delivery-net

# Test connectivity between containers
docker-compose exec worker1 ping master
```

### Build Issues
```bash
# Force rebuild
docker-compose build --no-cache

# Clean and rebuild
docker-compose down
docker system prune -f
docker-compose up --build
```

### Resource Issues
```bash
# Monitor resource usage
docker stats

# Check available resources
docker system df
```

## Development Tips

1. **Live Development**: Use local mode for faster iteration during development
2. **Testing**: Use Docker mode for integration testing and production-like environment
3. **Debugging**: Access container shells with `docker-compose exec [service] /bin/bash`
4. **Logs**: Use `docker-compose logs -f` to monitor real-time logs
5. **Networking**: All services can communicate using container names (e.g., `master`, `worker1`)

## Port Mapping

| Service | Container Port | Host Port | Purpose |
|---------|---------------|-----------|---------|
| Master | 8080 | 8080 | Main coordination service |
| Worker1 | 8090 | 8090 | Data processing |
| Worker2 | 8091 | 8091 | Data processing |
| Worker3 | 8092 | 8092 | Data processing |
| Reducer1 | 8095 | 8095 | Result aggregation |
| Reducer2 | 8096 | 8096 | Result aggregation |

## Performance Tuning

Each container is configured with:
- **Memory limit**: 512MB (`JAVA_OPTS=-Xmx512m`)
- **Restart policy**: Automatic restart on failure
- **Health checks**: Built-in service monitoring

For production deployment, consider:
- Increasing memory limits based on load
- Adding persistent volumes for data
- Implementing proper logging aggregation
- Setting up monitoring and alerting 