# Food Delivery System

## Overview
The Food Delivery System is a comprehensive application designed to facilitate online food ordering and delivery. It consists of multiple components, including a backend server, a manager console application, an Android client application, and a dummy client for testing purposes. The system allows managers to manage stores and products, while customers can browse stores, filter products, and place orders.

## Project Structure
The project is organized into several modules:

- **backend**: Contains the server-side implementation, including the Master and Worker components, MapReduce framework, and data models.
- **manager-console**: A console application for managers to manage stores and generate reports.
- **android-client**: An Android application that serves as the user interface for customers to interact with the food delivery system.
- **common**: Contains protocol definitions for communication between clients and servers.
- **dummy-client**: A simple client application for testing purposes.
- **sample-data**: Contains sample store data and images for testing the application.

## Features
### Manager Features
- Add and manage stores.
- Add, remove, and update products.
- View total sales by product and store category.
- Console-based interface for management operations.

### Customer Features
- Browse stores within a 5 km radius.
- Filter stores by food category, ratings, and price range.
- Place orders for selected products.
- Rate stores based on customer experience.

## Technologies Used
- **Backend**: TCP Sockets, MapReduce framework.
- **Frontend**: Android.
- **Build Tools**: Maven for backend and Gradle for Android client.

## Getting Started
1. **Clone the repository**:
   ```
   git clone https://github.com/Thanos-png/food-delivery-system.git
   ```
2. **Build the Project**:
   Build the common module first (since backend depends on it):
   ```
   cd common
   mvn clean install
   ```
   Build the backend:
   ```
   cd ../backend
   mvn clean install
   ```
   Build the manager console:
   ```
   cd ../manager-console
   mvn clean install
   cd ..
   ```
   Copy dependencies to the target directory:
   ```
   mvn dependency:copy-dependencies -DoutputDirectory=target/dependency -f backend/pom.xml
   ```
3. **Run the Worker server**:
   Start the worker server first (it will start 5 worker instances based on config):
   ```
   java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/*:common/target/common-1.0-SNAPSHOT.jar worker.WorkerServer
   ```
4. **Run the Master server**:
   In an other CLI session start the master server from the food-delivery-system directory:
   ```
   java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/*:common/target/common-1.0-SNAPSHOT.jar master.MasterServer
   ```
5. **Run the Manager Console**:
   Execute the `ManagerConsole` class to manage stores and products:
   ```
   java -cp manager-console/target/manager-console-1.0-SNAPSHOT.jar:manager-console/target/dependency/*:common/target/common-1.0-SNAPSHOT.jar:backend/target/backend-1.0-SNAPSHOT.jar main.java.ManagerConsole
   ```
6. **Run the Android Client**:
   Open the Android project in Android Studio and run the application on an emulator or physical device.

## Common Erros
1. **java.net.BindException: Address already in use**
   Fix: Run the following commands, replace [PID] with the actual number
   ```
   ps aux | grep WorkerServer
   kill -9 [PID]
   ```

## Contributing
Contributions are welcome! Please submit a pull request or open an issue for any enhancements or bug fixes.
