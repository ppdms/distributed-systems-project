# Dockerfile for Food Delivery System Worker/Reducer nodes
FROM openjdk:11-jre-slim

# Install necessary tools
RUN apt-get update && apt-get install -y \
    netcat \
    telnet \
    net-tools \
    && rm -rf /var/lib/apt/lists/*

# Create app directory
WORKDIR /app

# Copy the compiled classes and dependencies
COPY target/classes /app/classes
COPY target/dependency /app/dependency
COPY src/main/resources/config.properties /app/classes/config.properties
COPY sample-data /app/sample-data

# Set the classpath
ENV CLASSPATH="/app/classes:/app/dependency/*"

# Default to running a worker, but can be overridden
CMD ["java", "-cp", "/app/classes:/app/dependency/*", "worker.WorkerServer", "0"] 