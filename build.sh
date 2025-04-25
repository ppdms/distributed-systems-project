cd common
mvn clean install
cd ../backend
mvn clean install
cd ../manager-console
mvn clean install
cd ../dummy-client
mvn clean install
cd ..

mvn dependency:copy-dependencies -DoutputDirectory=target/dependency -f backend/pom.xml

tmux new-session -d -s food-delivery

tmux split-window -h -t food-delivery:0.0

tmux split-window -v -t food-delivery:0.0

tmux send-keys -t food-delivery:0.0 "cd $PWD && java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/\*:common/target/common-1.0-SNAPSHOT.jar worker.WorkerServer" C-m

tmux send-keys -t food-delivery:0.1 "cd $PWD && java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/\*:common/target/common-1.0-SNAPSHOT.jar master.MasterServer" C-m

tmux send-keys -t food-delivery:0.2 "cd $PWD && java -cp backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/\*:common/target/common-1.0-SNAPSHOT.jar:dummy-client/target/dummy-client-1.0-SNAPSHOT.jar DummyClient" C-m

tmux select-pane -t food-delivery:0.2

tmux attach -t food-delivery

#after: tmux kill-session -t food-delivery