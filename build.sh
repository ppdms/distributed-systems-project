#!/usr/bin/env bash

# Usage: ./build.sh [-r]
#   -r    skip Maven builds, just start tmux session

SKIP_BUILD=false
if [[ "$1" == "-r" ]]; then
  SKIP_BUILD=true
fi

if ! $SKIP_BUILD; then
  modules=(common backend manager-console dummy-client)
  needs_build=()

  for mod in "${modules[@]}"; do
    jar="$mod/target/${mod}-1.0-SNAPSHOT.jar"

    # rebuild if JAR missing or any source/POM is newer than the JAR
    if [ ! -f "$jar" ] || find "$mod/src" "$mod/pom.xml" -type f -newer "$jar" | grep -q '.'; then
      needs_build+=("$mod")
    fi
  done

  if [ ${#needs_build[@]} -eq 0 ]; then
    echo "→ No changes detected; skipping all builds."
  else
    for mod in "${needs_build[@]}"; do
      echo "→ Building $mod..."
      mvn -f "$mod/pom.xml" clean install
    done

    # always refresh backend deps
    echo "→ Copying backend dependencies..."
    mvn dependency:copy-dependencies \
      -DoutputDirectory=target/dependency \
      -f backend/pom.xml
  fi
fi

tmux new-session -d -s food-delivery

# top-left + top-right
tmux split-window -h -t food-delivery:0.0
# bottom-left
tmux split-window -v -t food-delivery:0.0
# bottom-right (split right pane)
tmux split-window -v -t food-delivery:0.2

# pane 0: worker server
tmux send-keys -t food-delivery:0.0 \
  "cd $PWD && java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/\*:common/target/common-1.0-SNAPSHOT.jar worker.WorkerServer" C-m

# pane 1: master server
tmux send-keys -t food-delivery:0.1 \
  "cd $PWD && java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/\*:common/target/common-1.0-SNAPSHOT.jar master.MasterServer" C-m

# pane 2: dummy client
tmux send-keys -t food-delivery:0.2 \
  "cd $PWD && java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/\*:common/target/common-1.0-SNAPSHOT.jar:dummy-client/target/dummy-client-1.0-SNAPSHOT.jar DummyClient" C-m

# pane 3: manager console
tmux send-keys -t food-delivery:0.3 \
  "cd $PWD && java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/\*:common/target/common-1.0-SNAPSHOT.jar:manager-console/target/manager-console-1.0-SNAPSHOT.jar ManagerConsole" C-m

# start in dummy-client pane
tmux select-pane -t food-delivery:0.2
tmux attach -t food-delivery

# after: tmux kill-session -t food-delivery