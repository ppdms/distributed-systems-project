#!/usr/bin/env bash

# Script to setup and run the distributed food delivery system
# Supports both Docker (distributed) and local deployment modes
# Compatible with both bash and zsh shells

set -e

# Detect shell and set compatibility
if [ -n "${ZSH_VERSION:-}" ]; then
    # zsh compatibility
    setopt SH_WORD_SPLIT
    SCRIPT_DIR="$(cd "$(dirname "${(%):-%x}")" && pwd)"
else
    # bash compatibility
    SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
fi

PROJECT_ROOT_DIR="${SCRIPT_DIR}"
PROJECT_NAME="food-delivery"

# Deployment mode variables
DEPLOYMENT_MODE="docker"  # default to docker
TMUX_SESSION_NAME="${PROJECT_NAME}-${DEPLOYMENT_MODE}"
DOCKER_COMPOSE_FILE="${PROJECT_ROOT_DIR}/docker/docker-compose.yml"
DOCKER_COMPOSE_CMD="docker-compose -f ${DOCKER_COMPOSE_FILE}"

# Colors for output - fixed to work properly
if [[ -t 1 ]]; then
    RED='\033[0;31m'
    GREEN='\033[0;32m'
    YELLOW='\033[1;33m'
    BLUE='\033[0;34m'
    PURPLE='\033[0;35m'
    CYAN='\033[0;36m'
    NC='\033[0m' # No Color
else
    # No colors for non-terminal output
    RED=''
    GREEN=''
    YELLOW=''
    BLUE=''
    PURPLE=''
    CYAN=''
    NC=''
fi

# Cross-platform date function
get_file_mtime() {
    local file="$1"
    if [[ "$OSTYPE" == "darwin"* ]]; then
        # macOS
        stat -f %m "$file" 2>/dev/null || echo "0"
    else
        # Linux
        stat -c %Y "$file" 2>/dev/null || echo "0"
    fi
}

# Cross-platform date formatting
format_timestamp() {
    local timestamp="$1"
    if [[ "$OSTYPE" == "darwin"* ]]; then
        # macOS
        date -r "$timestamp" 2>/dev/null || echo "invalid date"
    else
        # Linux
        date -d "@$timestamp" 2>/dev/null || echo "invalid date"
    fi
}

function print_usage() {
    echo -e "${BLUE}Usage: ./start-distributed.sh [mode] [command]${NC}"
    echo ""
    echo -e "${CYAN}Deployment Modes:${NC}"
    echo "  docker         - Run services in Docker containers (default)"
    echo "  local          - Run services locally on host machine"
    echo ""
    echo -e "${CYAN}Commands:${NC}"
    echo "  setup          - Build projects (if changed), start services, and attach to tmux session"
    echo "  rebuild-setup  - Force rebuild all projects, start services, and attach to tmux session"
    echo "  start          - Start existing services (no tmux session created automatically)"
    echo "  stop           - Stop services (and kill tmux session if running)"
    echo "  restart        - Restart services"
    echo "  clean          - Stop and remove services/containers (and kill tmux session)"
    echo "  status         - Show status of services"
    echo "  logs           - Show logs from a specific service or all"
    echo "  shell          - Open shell in a specific container (Docker mode only)"
    echo "  test           - Run a quick connectivity test"
    echo "  monitor        - Monitor resource usage"
    echo ""
    echo -e "${CYAN}Examples:${NC}"
    echo "  ./start-distributed.sh docker setup"
    echo "  ./start-distributed.sh local setup"
    echo "  ./start-distributed.sh docker stop"
    echo "  ./start-distributed.sh local rebuild-setup"
    echo ""
    echo -e "${CYAN}Features:${NC}"
    echo "  • Mouse support and clipboard integration in tmux"
    echo "  • Select text to automatically copy to system clipboard"
    echo "  • Improved window layouts and navigation (Ctrl+Left/Right)"
    echo "  • Real-time service logs in organized panes"
    echo ""
    echo -e "${YELLOW}Note: If no mode is specified, 'docker' is assumed for backward compatibility${NC}"
}

function check_prerequisites() {
    echo -e "${BLUE}Checking prerequisites for ${DEPLOYMENT_MODE} mode...${NC}"
    
    # Common prerequisites
    if ! command -v tmux &> /dev/null; then
        echo -e "${RED}Error: tmux command not found. Please install tmux.${NC}"
        exit 1
    fi
    if ! command -v mvn &> /dev/null; then
        echo -e "${RED}Error: mvn (Maven) command not found. Please install Maven.${NC}"
        exit 1
    fi
    
    # Mode-specific prerequisites
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        if ! command -v docker &> /dev/null; then
            echo -e "${RED}Error: docker command not found${NC}"
            exit 1
        fi
        if ! command -v docker-compose &> /dev/null; then
            echo -e "${RED}Error: docker-compose command not found${NC}"
            exit 1
        fi
        if [[ "$OSTYPE" == "darwin"* ]]; then
            # macOS - check for colima or Docker Desktop
            if ! docker info >/dev/null 2>&1; then
                echo -e "${RED}Error: Docker is not running. Please start Docker Desktop or colima:${NC}"
                echo "  For colima: colima start"
                echo "  For Docker Desktop: Start Docker Desktop application"
                exit 1
            fi
        else
            # Linux - check if docker daemon is running
            if ! docker info >/dev/null 2>&1; then
                echo -e "${RED}Error: Docker daemon is not running. Please start Docker.${NC}"
                exit 1
            fi
        fi
    elif [ "$DEPLOYMENT_MODE" = "local" ]; then
        if ! command -v java &> /dev/null; then
            echo -e "${RED}Error: java command not found. Please install Java 11 or later.${NC}"
            exit 1
        fi
        # Check Java version
        java_version=$(java -version 2>&1 | head -n 1 | cut -d'"' -f2 | cut -d'.' -f1)
        if [ "$java_version" -lt 11 ]; then
            echo -e "${RED}Error: Java 11 or later is required. Found Java $java_version.${NC}"
            exit 1
        fi
    fi
    
    echo -e "${GREEN}Prerequisites check passed for ${DEPLOYMENT_MODE} mode${NC}"
}

function build_project() {
    echo -e "${BLUE}Building Java projects (if necessary)...${NC}"
    
    local modules_to_build=("common" "backend" "dummy-client" "manager-console")
    local any_module_rebuilt=false
    local config_suffix=""
    
    # Determine which config to use based on deployment mode
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        config_suffix="-docker"
    else
        config_suffix="-local"
    fi

    for mod in "${modules_to_build[@]}"; do
        echo -e "${BLUE}--- Checking module: $mod ---${NC}"
        local module_root_dir
        local module_pom_file
        local module_src_dir
        local marker_file
        local config_file_to_check=""

        if [ "$mod" = "backend" ]; then
            module_root_dir="${PROJECT_ROOT_DIR}/backend"
            module_pom_file="${PROJECT_ROOT_DIR}/backend/pom.xml"
            module_src_dir="${PROJECT_ROOT_DIR}/backend/src"
            marker_file="${PROJECT_ROOT_DIR}/backend/target/.build_timestamp_${DEPLOYMENT_MODE}"
            if [ "$DEPLOYMENT_MODE" = "docker" ]; then
                config_file_to_check="${PROJECT_ROOT_DIR}/docker/config${config_suffix}.properties"
            else
                config_file_to_check="${PROJECT_ROOT_DIR}/backend/config${config_suffix}.properties"
            fi
        else
            module_root_dir="${PROJECT_ROOT_DIR}/${mod}"
            module_pom_file="${PROJECT_ROOT_DIR}/${mod}/pom.xml"
            module_src_dir="${PROJECT_ROOT_DIR}/${mod}/src"
            marker_file="${PROJECT_ROOT_DIR}/${mod}/target/.build_timestamp_${DEPLOYMENT_MODE}"
        fi

        local rebuild_required=false
        local current_latest_source_modification_time=0

        # Check if marker file exists
        if [ ! -f "$marker_file" ]; then
            echo -e "${YELLOW}No build timestamp marker found for $mod in $DEPLOYMENT_MODE mode. Build will be triggered.${NC}"
            rebuild_required=true
        fi

        # Check POM file
        if [ -f "$module_pom_file" ]; then
            local pom_mod_time
            pom_mod_time=$(get_file_mtime "$module_pom_file")
            current_latest_source_modification_time=$((pom_mod_time > current_latest_source_modification_time ? pom_mod_time : current_latest_source_modification_time))
        else
            echo -e "${RED}Warning: POM file '$module_pom_file' not found for module '$mod'. Build will be forced.${NC}"
            rebuild_required=true
        fi

        # Check Java source files
        if [ -d "$module_src_dir" ]; then
            local java_files
            java_files=$(find "$module_src_dir" -type f -name "*.java" 2>/dev/null || true)
            if [ -n "$java_files" ]; then
                local java_mod_time=0
                while IFS= read -r java_file; do
                    local file_mod_time
                    file_mod_time=$(get_file_mtime "$java_file")
                    java_mod_time=$((file_mod_time > java_mod_time ? file_mod_time : java_mod_time))
                done <<< "$java_files"
                current_latest_source_modification_time=$((java_mod_time > current_latest_source_modification_time ? java_mod_time : current_latest_source_modification_time))
            fi
        fi
        
        # Check specific config file for backend
        if [ -n "$config_file_to_check" ]; then
            if [ -f "$config_file_to_check" ]; then
                local config_mod_time
                config_mod_time=$(get_file_mtime "$config_file_to_check")
                current_latest_source_modification_time=$((config_mod_time > current_latest_source_modification_time ? config_mod_time : current_latest_source_modification_time))
            else
                echo -e "${YELLOW}Warning: Expected config file '$config_file_to_check' not found for module '$mod'.${NC}"
            fi
        fi

        # Check if rebuild is needed based on timestamps
        if [ "$rebuild_required" = false ]; then
            local build_timestamp_marker_time
            build_timestamp_marker_time=$(get_file_mtime "$marker_file")
            
            echo "DEBUG: Module $mod - Checking timestamps:"
            echo "DEBUG:   Latest source mod time (epoch): $current_latest_source_modification_time ($(format_timestamp $current_latest_source_modification_time))"
            echo "DEBUG:   Build marker time (epoch)   : $build_timestamp_marker_time ($(format_timestamp $build_timestamp_marker_time))"
            
            if (( current_latest_source_modification_time > build_timestamp_marker_time )); then
                echo -e "${YELLOW}Source files for $mod are newer than last build. Build will be triggered.${NC}"
                rebuild_required=true
            else
                echo "DEBUG:   Sources are not newer than marker. No rebuild needed."
            fi
        fi
        
        if [ "$rebuild_required" = true ]; then
            echo -e "${YELLOW}→ Rebuilding $mod for $DEPLOYMENT_MODE mode...${NC}"
            any_module_rebuilt=true
            
            mkdir -p "$(dirname "$marker_file")"

            if [ "$mod" = "backend" ]; then
                mvn -f "${PROJECT_ROOT_DIR}/backend/pom.xml" clean install
                if [ $? -ne 0 ]; then 
                    echo -e "${RED}Error: Maven build failed for $mod${NC}"
                    exit 1
                fi
                
                # Always copy dependencies for backend as local mode also uses backend/target/dependency/* in classpath
                echo -e "${YELLOW}→ Copying backend dependencies...${NC}"
                mvn -f "${PROJECT_ROOT_DIR}/backend/pom.xml" dependency:copy-dependencies -DoutputDirectory="${PROJECT_ROOT_DIR}/backend/target/dependency" -q
                if [ $? -ne 0 ]; then 
                    echo -e "${RED}Error: Backend dependency copy failed${NC}"
                    exit 1
                fi

                echo -e "${YELLOW}→ Preparing backend config for $DEPLOYMENT_MODE mode...${NC}"
                if [ "$DEPLOYMENT_MODE" = "docker" ]; then
                    local source_config="${PROJECT_ROOT_DIR}/docker/config${config_suffix}.properties"
                else
                    local source_config="${PROJECT_ROOT_DIR}/backend/config${config_suffix}.properties"
                fi
                local target_config="${PROJECT_ROOT_DIR}/backend/src/main/resources/config.properties"
                
                if [ -f "$source_config" ]; then
                    cp "$source_config" "$target_config"
                    if [ $? -ne 0 ]; then 
                        echo -e "${RED}Error: Backend config copy failed${NC}"
                        exit 1
                    fi
                else
                    echo -e "${RED}Error: $source_config not found. Cannot prepare backend config.${NC}"
                    exit 1
                fi
            else
                mvn -f "${PROJECT_ROOT_DIR}/${mod}/pom.xml" clean install
                if [ $? -ne 0 ]; then 
                    echo -e "${RED}Error: Maven build failed for $mod${NC}"
                    exit 1
                fi
            fi
            touch "$marker_file"
            echo -e "${GREEN}→ $mod rebuilt successfully for $DEPLOYMENT_MODE mode.${NC}"
        else
            echo -e "${GREEN}→ $mod is up-to-date for $DEPLOYMENT_MODE mode. Build skipped.${NC}"
        fi
        echo -e "${BLUE}--- Finished checking module: $mod ---${NC}"
    done
    
    if [ "$any_module_rebuilt" = true ]; then
        echo -e "${GREEN}Project build process completed. Some modules were rebuilt.${NC}"
    else
        echo -e "${GREEN}All project modules are up-to-date. No builds performed.${NC}"
    fi
}

function setup_services_only() {
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        setup_docker_containers_only
    else
        setup_local_services_only
    fi
}

function setup_docker_containers_only() {
    echo -e "${BLUE}Setting up Docker containers...${NC}"
    
    echo -e "${BLUE}Bringing down any existing Docker containers...${NC}"
    ${DOCKER_COMPOSE_CMD} down --remove-orphans 2>/dev/null || true
    echo -e "${BLUE}Building Docker images (if changed) and starting containers...${NC}"
    ${DOCKER_COMPOSE_CMD} build 
    ${DOCKER_COMPOSE_CMD} up -d
    echo -e "${GREEN}Containers are starting up...${NC}"
    wait_for_services
    echo -e "${GREEN}All containers are ready for tmux session!${NC}"
}

function setup_tmux_clipboard_config() {
    echo -e "${BLUE}→ Configuring tmux clipboard support...${NC}"
    
    # Set terminal type and configure tmux for clipboard
    export TERM=screen-256color
    
    # Create temporary tmux config for this session
    local temp_tmux_config="/tmp/tmux-${TMUX_SESSION_NAME}.conf"
    cat > "$temp_tmux_config" << 'EOF'
# Enable mouse support
set -g mouse on

# Enable clipboard integration
set -g set-clipboard on

# Copy mode settings
setw -g mode-keys vi

# Copy to system clipboard when selecting with mouse
bind-key -T copy-mode-vi MouseDragEnd1Pane send-keys -X copy-pipe-and-cancel "xclip -selection clipboard -i"
bind-key -T copy-mode MouseDragEnd1Pane send-keys -X copy-pipe-and-cancel "xclip -selection clipboard -i"

# Enable automatic copy to clipboard on selection
bind-key -T copy-mode-vi y send-keys -X copy-pipe-and-cancel "xclip -selection clipboard -i"
bind-key -T copy-mode-vi Enter send-keys -X copy-pipe-and-cancel "xclip -selection clipboard -i"

# Status bar improvements
set -g status-bg colour235
set -g status-fg colour136
set -g status-left '#[fg=colour166][#S] '
set -g status-right '#[fg=colour166]%H:%M %d-%b-%y'

# Window navigation improvements
bind -n C-Left previous-window
bind -n C-Right next-window
EOF

    # Store config path for session cleanup
    export TMUX_TEMP_CONFIG="$temp_tmux_config"
}

function setup_local_services_only() {
    echo -e "${BLUE}Setting up local services...${NC}"
    
    # Kill any existing local services
    stop_local_services_only
    
    echo -e "${BLUE}Starting local services...${NC}"
    # Services will be started in tmux session
    echo -e "${GREEN}Local services ready for tmux session!${NC}"
}

function setup_tmux_and_run() {
    check_prerequisites 
    build_project       
    setup_services_only 

    echo -e "${BLUE}Creating tmux session: ${TMUX_SESSION_NAME}${NC}"
    
    tmux kill-session -t "${TMUX_SESSION_NAME}" 2>/dev/null || true
    
    # Configure tmux for clipboard support
    setup_tmux_clipboard_config

    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        setup_docker_tmux_session
    else
        setup_local_tmux_session
    fi

    echo -e "${GREEN}Attaching to tmux session: ${TMUX_SESSION_NAME}${NC}"
    echo -e "${CYAN}Tmux clipboard enabled - select text to copy to system clipboard${NC}"
    tmux attach-session -t "${TMUX_SESSION_NAME}"
}

function setup_docker_tmux_session() {
    echo -e "${BLUE}→ Setting up Docker tmux session...${NC}"
    
    # Create session with config file
    if [ -n "${TMUX_TEMP_CONFIG:-}" ] && [ -f "${TMUX_TEMP_CONFIG}" ]; then
        tmux -f "${TMUX_TEMP_CONFIG}" new-session -d -s "${TMUX_SESSION_NAME}" -n "Clients"
    else
        tmux new-session -d -s "${TMUX_SESSION_NAME}" -n "Clients"
    fi
    tmux split-window -h -p 50 -t "${TMUX_SESSION_NAME}:Clients.0"

    local dummy_client_cp="backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/*:common/target/common-1.0-SNAPSHOT.jar:dummy-client/target/dummy-client-1.0-SNAPSHOT.jar"
    local manager_console_cp="backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/*:common/target/common-1.0-SNAPSHOT.jar:manager-console/target/manager-console-1.0-SNAPSHOT.jar"

    tmux send-keys -t "${TMUX_SESSION_NAME}:Clients.0" "cd '$PROJECT_ROOT_DIR' ; echo 'Dummy Client (Clients.0)...'; java -cp '$dummy_client_cp' DummyClient" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:Clients.1" "cd '$PROJECT_ROOT_DIR' ; echo 'Manager Console (Clients.1)...'; java -cp '$manager_console_cp' ManagerConsole" C-m

    # Create ServiceLogs window
    tmux new-window -t "${TMUX_SESSION_NAME}" -n "ServiceLogs"
    tmux split-window -v -p 67 -t "${TMUX_SESSION_NAME}:ServiceLogs.0"
    tmux split-window -v -p 50 -t "${TMUX_SESSION_NAME}:ServiceLogs.0"
    tmux split-window -h -p 50 -t "${TMUX_SESSION_NAME}:ServiceLogs.0"
    tmux split-window -h -p 50 -t "${TMUX_SESSION_NAME}:ServiceLogs.2"
    tmux split-window -h -p 50 -t "${TMUX_SESSION_NAME}:ServiceLogs.1"

    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.0" "echo 'Master Logs (ServiceLogs.0)...'; docker logs -f food-delivery-master" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.3" "echo 'Worker1 Logs (ServiceLogs.3)...'; docker logs -f food-delivery-worker1" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.2" "echo 'Worker2 Logs (ServiceLogs.2)...'; docker logs -f food-delivery-worker2" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.4" "echo 'Worker3 Logs (ServiceLogs.4)...'; docker logs -f food-delivery-worker3" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.1" "echo 'Reducer1 Logs (ServiceLogs.1)...'; docker logs -f food-delivery-reducer1" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.5" "echo 'Reducer2 Logs (ServiceLogs.5)...'; docker logs -f food-delivery-reducer2" C-m

    tmux select-layout -t "${TMUX_SESSION_NAME}:ServiceLogs" tiled 
    tmux select-window -t "${TMUX_SESSION_NAME}:Clients"
    tmux select-pane -t "${TMUX_SESSION_NAME}:Clients.0" 
}

function setup_local_tmux_session() {
    echo -e "${BLUE}→ Setting up local tmux session (improved layout)...${NC}"
    
    local backend_cp="backend/target/backend-1.0-SNAPSHOT.jar:backend/target/dependency/*:common/target/common-1.0-SNAPSHOT.jar"
    local dummy_client_cp="$backend_cp:dummy-client/target/dummy-client-1.0-SNAPSHOT.jar"
    local manager_console_cp="$backend_cp:manager-console/target/manager-console-1.0-SNAPSHOT.jar"

    # Create ServiceLogs window first (primary window for monitoring)
    if [ -n "${TMUX_TEMP_CONFIG:-}" ] && [ -f "${TMUX_TEMP_CONFIG}" ]; then
        tmux -f "${TMUX_TEMP_CONFIG}" new-session -d -s "${TMUX_SESSION_NAME}" -n "ServiceLogs"
    else
        tmux new-session -d -s "${TMUX_SESSION_NAME}" -n "ServiceLogs"
    fi
    
    # Create 6 panes for services (matching setup-local-tmux.sh layout)
    tmux split-window -v -t "${TMUX_SESSION_NAME}:ServiceLogs"
    tmux split-window -h -t "${TMUX_SESSION_NAME}:ServiceLogs.0"
    tmux split-window -h -t "${TMUX_SESSION_NAME}:ServiceLogs.1"
    tmux split-window -v -t "${TMUX_SESSION_NAME}:ServiceLogs.2"
    tmux split-window -v -t "${TMUX_SESSION_NAME}:ServiceLogs.3"

    # Start services in panes
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.0" "cd '$PROJECT_ROOT_DIR' && echo 'Starting Master Server...' && java -cp '$backend_cp' master.MasterServer" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.1" "cd '$PROJECT_ROOT_DIR' && echo 'Starting Worker 0...' && java -cp '$backend_cp' worker.WorkerServer 0" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.2" "cd '$PROJECT_ROOT_DIR' && echo 'Starting Worker 1...' && java -cp '$backend_cp' worker.WorkerServer 1" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.3" "cd '$PROJECT_ROOT_DIR' && echo 'Starting Worker 2...' && java -cp '$backend_cp' worker.WorkerServer 2" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.4" "cd '$PROJECT_ROOT_DIR' && echo 'Starting Reducer 0...' && java -cp '$backend_cp' reducer.ReducerServer 0" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:ServiceLogs.5" "cd '$PROJECT_ROOT_DIR' && echo 'Starting Reducer 1...' && java -cp '$backend_cp' reducer.ReducerServer 1" C-m

    # Wait for services to start
    echo -e "${BLUE}Waiting for services to start...${NC}"
    sleep 5

    # Create Clients window
    tmux new-window -t "${TMUX_SESSION_NAME}" -n "Clients"
    tmux split-window -h -t "${TMUX_SESSION_NAME}:Clients"

    # Start client applications
    tmux send-keys -t "${TMUX_SESSION_NAME}:Clients.0" "cd '$PROJECT_ROOT_DIR' && echo 'Dummy Client ready...' && java -cp '$dummy_client_cp' DummyClient" C-m
    tmux send-keys -t "${TMUX_SESSION_NAME}:Clients.1" "cd '$PROJECT_ROOT_DIR' && echo 'Manager Console ready...' && java -cp '$manager_console_cp' ManagerConsole" C-m

    # Set default window and pane
    tmux select-window -t "${TMUX_SESSION_NAME}:Clients"
    tmux select-pane -t "${TMUX_SESSION_NAME}:Clients.0"
}

function start_services() {
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        start_docker_containers
    else
        start_local_services
    fi
}

function start_docker_containers() {
    echo -e "${BLUE}Starting Docker containers...${NC}"
    ${DOCKER_COMPOSE_CMD} start
    wait_for_services
    echo -e "${GREEN}All containers started${NC}"
}

function start_local_services() {
    echo -e "${BLUE}Starting local services...${NC}"
    echo -e "${YELLOW}Local services are managed through tmux sessions.${NC}"
    echo -e "${YELLOW}Use 'setup' command to start services in tmux.${NC}"
}

function stop_services_and_tmux() {
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        stop_docker_containers_and_tmux
    else
        stop_local_services_and_tmux
    fi
}

function stop_docker_containers_and_tmux() {
    echo -e "${BLUE}Stopping Docker containers...${NC}"
    ${DOCKER_COMPOSE_CMD} stop
    echo -e "${GREEN}All containers stopped${NC}"
    kill_tmux_session
}

function stop_local_services_and_tmux() {
    echo -e "${BLUE}Stopping local services...${NC}"
    stop_local_services_only
    kill_tmux_session
}

function stop_local_services_only() {
    # Kill Java processes for our services
    echo -e "${BLUE}Attempting to find local Java services based on command line patterns...${NC}"
    if ! command -v pgrep &> /dev/null; then
        echo -e "${RED}FATAL: 'pgrep' command not found. This script requires 'pgrep'. Please install it and ensure it's in your PATH.${NC}"
        return 1
    fi

    local pids_master pids_worker pids_reducer

    pids_master=$(pgrep -f "master\\.MasterServer" 2>/dev/null || true)

    pids_worker=$(pgrep -f "worker\\.WorkerServer" 2>/dev/null || true)

    pids_reducer=$(pgrep -f "reducer\\.ReducerServer" 2>/dev/null || true)

    local combined_pids_str="$pids_master $pids_worker $pids_reducer"
    # `pgrep` might output PIDs separated by newlines or spaces.
    # Convert newlines to spaces, then use xargs to trim and normalize spacing.
    # The result will be a space-separated list of PIDs, or an empty string.
    local pids_found=$(echo "$combined_pids_str" | tr '\n' ' ' | xargs)

    if [ -n "$pids_found" ]; then
        echo -e "${YELLOW}Found running local Java services. PIDs: $pids_found${NC}"
        echo -e "${YELLOW}Sending TERM signal...${NC}"
        echo "$pids_found" | xargs kill -TERM 2>/dev/null || true
        
        echo -e "${BLUE}Waiting for graceful shutdown (2 seconds)...${NC}"
        sleep 2
        
        # Re-check which PIDs are still running by trying to find them again
        pids_master=$(pgrep -f "master\\.MasterServer" 2>/dev/null || true)
        pids_worker=$(pgrep -f "worker\\.WorkerServer" 2>/dev/null || true)
        pids_reducer=$(pgrep -f "reducer\\.ReducerServer" 2>/dev/null || true)
        local remaining_combined_pids_str="$pids_master $pids_worker $pids_reducer"
        local remaining_pids=$(echo "$remaining_combined_pids_str" | tr '\n' ' ' | xargs)

        if [ -n "$remaining_pids" ]; then
            echo -e "${YELLOW}Some services did not stop. Force killing remaining PIDs: $remaining_pids${NC}"
            echo "$remaining_pids" | xargs kill -KILL 2>/dev/null || true
        fi
        echo -e "${GREEN}Local services stop process completed.${NC}"
    else
        echo -e "${GREEN}No local Java services matching expected patterns (master.MasterServer, worker.WorkerServer, reducer.ReducerServer) were found running.${NC}"
    fi
}

function kill_tmux_session() {
    echo -e "${BLUE}Killing tmux session ${TMUX_SESSION_NAME}...${NC}"
    tmux kill-session -t "${TMUX_SESSION_NAME}" 2>/dev/null || echo -e "${YELLOW}No active tmux session ${TMUX_SESSION_NAME} found or already killed.${NC}"
    
    # Clean up temporary tmux config
    if [ -n "${TMUX_TEMP_CONFIG:-}" ] && [ -f "${TMUX_TEMP_CONFIG}" ]; then
        rm -f "${TMUX_TEMP_CONFIG}"
        echo -e "${BLUE}Cleaned up temporary tmux config${NC}"
    fi
}

function restart_services() {
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        restart_docker_containers
    else
        restart_local_services
    fi
}

function restart_docker_containers() {
    echo -e "${BLUE}Restarting Docker containers...${NC}"
    ${DOCKER_COMPOSE_CMD} restart
    wait_for_services
    echo -e "${GREEN}All containers restarted${NC}"
}

function restart_local_services() {
    echo -e "${BLUE}Restarting local services...${NC}"
    stop_local_services_only
    echo -e "${YELLOW}Use 'setup' command to restart services in tmux.${NC}"
}

function clean_services_and_tmux() {
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        clean_docker_containers_and_tmux
    else
        clean_local_services_and_tmux
    fi
}

function clean_docker_containers_and_tmux() {
    echo -e "${YELLOW}This will remove all containers, images and kill the tmux session. Are you sure? (y/N)${NC}"
    read -r response
    if [[ "$response" =~ ^([yY][eE][sS]|[yY])$ ]]; then
        echo -e "${BLUE}Cleaning up Docker assets...${NC}"
        ${DOCKER_COMPOSE_CMD} down --remove-orphans --volumes
        local compose_project_name
        compose_project_name=$(basename "${PROJECT_ROOT_DIR}/backend")
        docker images --filter=reference="${compose_project_name}_*" -q | xargs -r docker rmi 2>/dev/null || true
        docker images --filter=reference='food-delivery-*' -q | xargs -r docker rmi 2>/dev/null || true
        echo -e "${GREEN}Docker cleanup completed${NC}"
        kill_tmux_session
    else
        echo -e "${YELLOW}Cleanup cancelled${NC}"
    fi
}

function clean_local_services_and_tmux() {
    echo -e "${YELLOW}This will stop all local services and kill the tmux session. Are you sure? (y/N)${NC}"
    read -r response
    if [[ "$response" =~ ^([yY][eE][sS]|[yY])$ ]]; then
        stop_local_services_only
        kill_tmux_session
        echo -e "${GREEN}Local cleanup completed${NC}"
    else
        echo -e "${YELLOW}Cleanup cancelled${NC}"
    fi
}

function show_status() {
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        show_docker_status
    else
        show_local_status
    fi
}

function show_docker_status() {
    echo -e "${BLUE}Docker Container Status:${NC}"
    ${DOCKER_COMPOSE_CMD} ps
    echo -e "\n${BLUE}Network Information:${NC}"
    local compose_project_name_from_dir
    compose_project_name_from_dir=$(basename "$(dirname "$DOCKER_COMPOSE_FILE")")
    local network_name_pattern1="${compose_project_name_from_dir}_food-delivery-net"
    local network_name_pattern2="food-delivery-net"

    local actual_network_name
    actual_network_name=$(docker network ls --filter name="^${network_name_pattern1}$" -q --format "{{.Name}}")
    if [ -z "${actual_network_name}" ]; then
         actual_network_name=$(docker network ls --filter name="^${network_name_pattern2}$" -q --format "{{.Name}}") 
    fi

    if [ -n "${actual_network_name}" ]; then
        docker network inspect "${actual_network_name}" --format='{{range .Containers}}{{.Name}}: {{.IPv4Address}}{{"\n"}}{{end}}'
    else
        echo "Network matching patterns '${network_name_pattern1}' or '${network_name_pattern2}' not found"
    fi
}

function show_local_status() {
    echo -e "${BLUE}Local Services Status:${NC}"
    local services=("master.MasterServer" "worker.WorkerServer" "reducer.ReducerServer")
    
    for service in "${services[@]}"; do
        local pids
        pids=$(pgrep -f "$service" 2>/dev/null || true)
        if [ -n "$pids" ]; then
            echo -e "${GREEN}$service: Running (PIDs: $pids)${NC}"
        else
            echo -e "${RED}$service: Not running${NC}"
        fi
    done
    
    echo -e "\n${BLUE}Port Status:${NC}"
    local ports=(8080 8090 8091 8092 8095 8096)
    for port in "${ports[@]}"; do
        if command -v lsof &> /dev/null; then
            local pid
            pid=$(lsof -ti:$port 2>/dev/null || true)
            if [ -n "$pid" ]; then
                echo -e "${GREEN}Port $port: In use (PID: $pid)${NC}"
            else
                echo -e "${RED}Port $port: Available${NC}"
            fi
        elif command -v netstat &> /dev/null; then
            if netstat -ln 2>/dev/null | grep -q ":$port "; then
                echo -e "${GREEN}Port $port: In use${NC}"
            else
                echo -e "${RED}Port $port: Available${NC}"
            fi
        else
            echo -e "${YELLOW}Port $port: Cannot check (no lsof or netstat)${NC}"
        fi
    done
}

function show_logs() {
    local service=${1:-}
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        show_docker_logs "$service"
    else
        show_local_logs "$service"
    fi
}

function show_docker_logs() {
    local service=${1:-}
    if [ -n "$service" ]; then
        echo -e "${BLUE}Showing Docker logs for $service:${NC}"
        ${DOCKER_COMPOSE_CMD} logs -f "$service"
    else
        echo -e "${BLUE}Showing Docker logs for all services:${NC}"
        ${DOCKER_COMPOSE_CMD} logs -f
    fi
}

function show_local_logs() {
    local service=${1:-}
    echo -e "${BLUE}Local services logs are shown in tmux session.${NC}"
    echo -e "${YELLOW}Use 'tmux attach -t ${TMUX_SESSION_NAME}' to view logs.${NC}"
}

function open_shell() {
    local service=${1:-food-delivery-worker1} 
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        echo -e "${BLUE}Opening shell in $service container:${NC}"
        ${DOCKER_COMPOSE_CMD} exec "$service" /bin/bash
    else
        echo -e "${YELLOW}Shell command is only available in Docker mode.${NC}"
        echo -e "${YELLOW}For local mode, services run directly on the host.${NC}"
    fi
}

function wait_for_services() {
    echo -e "${BLUE}Waiting for services to be ready...${NC}"
    local max_attempts=60 
    local attempt=1
    
    local services_to_check=(
        "master:8080"
        "worker1:8090"
        "worker2:8091"
        "worker3:8092"
        "reducer1:8095"
        "reducer2:8096"
    )
    local all_ports_open=true

    echo -e "${BLUE}Checking service ports...${NC}"
    for service_port_pair in "${services_to_check[@]}"; do
        IFS=':' read -r service_name port <<< "$service_port_pair"
        echo -n "  Waiting for $service_name (port $port)"
        attempt=1
        local port_open=false
        while [ $attempt -le $max_attempts ]; do
            echo -n "."
            if command -v nc &> /dev/null && nc -z localhost "$port" 2>/dev/null; then
                port_open=true
                break
            elif command -v telnet &> /dev/null; then
                if timeout 1 telnet localhost "$port" 2>/dev/null | grep -q "Connected"; then
                    port_open=true
                    break
                fi
            fi
            sleep 1 
            ((attempt++))
        done
        echo ""
        if [ "$port_open" = true ]; then
            echo -e "  ${GREEN}$service_name port $port is open.${NC}"
        else
            echo -e "  ${RED}Warning: $service_name port $port did not open after $max_attempts seconds.${NC}"
            all_ports_open=false
        fi
    done

    if [ "$all_ports_open" = true ]; then
        echo -e "${GREEN}All critical service ports are open!${NC}"
        echo -e "${BLUE}Allowing a few more seconds for services to fully initialize...${NC}"
        sleep 5 
        echo -e "${GREEN}Proceeding to tmux setup.${NC}"
        return 0
    else
        echo -e "\n${YELLOW}Warning: Not all service ports opened. Proceeding, but there might be issues.${NC}"
        return 1 
    fi
}

function run_connectivity_test() {
    echo -e "${BLUE}Running connectivity test for ${DEPLOYMENT_MODE} mode...${NC}"
    local services_to_check=(
        "master:8080"
        "worker1:8090"
        "worker2:8091"
        "worker3:8092"
        "reducer1:8095"
        "reducer2:8096"
    )

    for service_port_pair in "${services_to_check[@]}"; do
        IFS=':' read -r service_name port <<< "$service_port_pair"
        echo -n "Testing if $service_name service port $port is open... "
        if command -v nc &> /dev/null && nc -z localhost "$port" 2>/dev/null; then
            echo -e "${GREEN}OK (Port Open)${NC}"
        elif command -v telnet &> /dev/null; then
            if timeout 1 telnet localhost "$port" 2>/dev/null | grep -q "Connected"; then
                echo -e "${GREEN}OK (Port Open)${NC}"
            else
                echo -e "${RED}FAILED (Port Closed)${NC}"
            fi
        else
            echo -e "${YELLOW}UNKNOWN (No nc or telnet available)${NC}"
        fi
    done

    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        echo -e "\n${BLUE}Docker Container Status:${NC}"
        local docker_services=("master" "worker1" "worker2" "worker3" "reducer1" "reducer2")
        
        for service_name_short in "${docker_services[@]}"; do
            local actual_service_name_in_compose="food-delivery-${service_name_short}"
            echo -n "Testing if service ${actual_service_name_in_compose} container is running... "
            
            if ${DOCKER_COMPOSE_CMD} ps -q "${actual_service_name_in_compose}" | grep -q .; then
                local is_running
                is_running=$(${DOCKER_COMPOSE_CMD} ps "${actual_service_name_in_compose}" | awk 'NR>1 && / Up / {print "true"}')
                if [ "$is_running" = "true" ]; then
                   echo -e "${GREEN}OK (Service ${actual_service_name_in_compose} is Up)${NC}"
                else
                   echo -e "${RED}FAILED (Service ${actual_service_name_in_compose} is not Up)${NC}"
                fi
            else
                echo -e "${RED}FAILED (Service ${actual_service_name_in_compose} not found)${NC}"
            fi
        done
    fi
}

function monitor_services() {
    if [ "$DEPLOYMENT_MODE" = "docker" ]; then
        monitor_docker_containers
    else
        monitor_local_services
    fi
}

function monitor_docker_containers() {
    echo -e "${BLUE}Monitoring Docker container resource usage (Ctrl+C to stop):${NC}"
    ${DOCKER_COMPOSE_CMD} ps -q | xargs -r docker stats
}

function monitor_local_services() {
    echo -e "${BLUE}Monitoring local services resource usage (Ctrl+C to stop):${NC}"
    local pids
    pids=$(pgrep -f "master.MasterServer\|worker.WorkerServer\|reducer.ReducerServer" 2>/dev/null || true)
    if [ -n "$pids" ]; then
        if command -v htop &> /dev/null; then
            htop -p "$pids"
        elif command -v top &> /dev/null; then
            top -p "$pids"
        else
            echo -e "${YELLOW}No htop or top available for monitoring${NC}"
            ps -p "$pids" -o pid,ppid,cmd,%cpu,%mem
        fi
    else
        echo -e "${YELLOW}No local services running to monitor${NC}"
    fi
}

function cleanup() {
    echo -e "\n${YELLOW}Initiating cleanup due to script exit or interrupt...${NC}"
    if declare -f stop_services_and_tmux &>/dev/null; then
        stop_services_and_tmux 
    else
        echo -e "${RED}Error: stop_services_and_tmux function not found during cleanup.${NC}"
    fi
    echo -e "${GREEN}Cleanup complete.${NC}"
}
trap cleanup SIGINT SIGTERM

function force_rebuild_and_setup() {
    echo -e "${YELLOW}Forcing rebuild of all modules for ${DEPLOYMENT_MODE} mode...${NC}"
    local modules_to_clean_markers=("common" "backend" "dummy-client" "manager-console")
    for mod in "${modules_to_clean_markers[@]}"; do
        local marker_file_to_remove
        if [ "$mod" = "backend" ]; then
            marker_file_to_remove="${PROJECT_ROOT_DIR}/backend/target/.build_timestamp_${DEPLOYMENT_MODE}"
        else
            marker_file_to_remove="${PROJECT_ROOT_DIR}/${mod}/target/.build_timestamp_${DEPLOYMENT_MODE}"
        fi
        if [ -f "$marker_file_to_remove" ]; then
            echo -e "${YELLOW}→ Removing build marker for $mod: $marker_file_to_remove${NC}"
            rm -f "$marker_file_to_remove"
        else
            echo -e "${YELLOW}→ No build marker found for $mod (or already removed).${NC}"
        fi
    done
    echo -e "${GREEN}All build markers removed. Proceeding with setup...${NC}"
    setup_tmux_and_run
}

# Parse arguments
if [ $# -eq 0 ]; then
    print_usage
    exit 1
fi

# Check if first argument is a deployment mode
if [ "$1" = "docker" ] || [ "$1" = "local" ]; then
    DEPLOYMENT_MODE="$1"
    TMUX_SESSION_NAME="${PROJECT_NAME}-${DEPLOYMENT_MODE}"
    shift
    if [ $# -eq 0 ]; then
        print_usage
        exit 1
    fi
fi

COMMAND="$1"
shift

case "$COMMAND" in
    setup)
        setup_tmux_and_run
        ;;
    rebuild-setup)
        force_rebuild_and_setup
        ;;
    start)
        start_services
        ;;
    stop)
        stop_services_and_tmux
        ;;
    restart)
        restart_services
        ;;
    clean)
        clean_services_and_tmux
        ;;
    status)
        show_status
        ;;
    logs)
        show_logs "$@"
        ;;
    shell)
        open_shell "$@"
        ;;
    test)
        run_connectivity_test
        ;;
    monitor)
        monitor_services
        ;;
    *)
        echo -e "${RED}Error: Unknown command '$COMMAND'${NC}"
        print_usage
        exit 1
        ;;
esac

exit 0 