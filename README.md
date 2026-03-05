# ChatSpace (Java) — Room Chat with Admin Controls

ChatSpace is a **Java Socket + Swing** chat app with **room codes**, a **WhatsApp-style UI**, and **admin controls**.

## Features

* Create / Join room with **Room Code**
* Real-time messages (sent right, received left)
* **Timestamps**, **typing indicator**, **delivered ticks** ✓ / ✓✓
* Admin: **see online users**, **remove users**, **end room**
* Reactions (👍 ❤️ 😂 😮), message **delete**, **search**, **dark mode**

## Run

Compile:

```bash
javac server.java
javac client.java
```

Start server:

```bash
java Server
```

Start clients (new terminals):

```bash
java Client
```

## LAN use (different devices)

In `Client.java`, replace `localhost` with the server PC IP:

```java
new Socket("SERVER_IP_HERE", 1234);
```
