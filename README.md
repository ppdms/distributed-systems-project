# Food Delivery System

## Overview
The Food Delivery System is a comprehensive application designed to facilitate online food ordering and delivery. It consists of multiple components, including a backend server, a manager console application, an Android client application, and a dummy client for testing purposes. The system allows managers to manage stores and products, while customers can browse stores, filter products, and place orders.

## Project Structure
The project is organized into several modules:

- **backend**: Contains the server-side implementation, including the Master and Worker components, MapReduce framework, and data models.
- **manager-console**: A console application for managers to manage stores and generate reports.
- **android-client**: An Android application that serves as the user interface for customers to interact with the food delivery system.
- **common**: Contains shared data transfer objects (DTOs) and protocol definitions for communication between clients and servers.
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
- **Backend**: Java, TCP Sockets, MapReduce framework.
- **Frontend**: Android, Java.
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
   Then build the backend by running:
   ```
   cd ../backend
   mvn clean install
   cd ..
   ```
3. **Run the Master server**:
   From the food-delivery-system directory run:
   ```
   java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/*:common/target/common-1.0-SNAPSHOT.jar master.MasterServer
   ```
4. **Run the Manager Console**:
   Execute the `ManagerConsole` class to manage stores and products.
5. **Run the Android Client**:
   Open the Android project in Android Studio and run the application on an emulator or physical device.

## Contributing
Contributions are welcome! Please submit a pull request or open an issue for any enhancements or bug fixes.
