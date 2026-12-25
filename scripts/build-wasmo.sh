#!/bin/bash
set -e

echo "=== ReplyAI - Building Wasmo (WhatsApp Web) for Android ==="

# Configuration
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
WRAPPER_DIR="$PROJECT_DIR/waclient-go-wrapper"
OUTPUT_DIR="$PROJECT_DIR/features/waclient/libs"
ANDROID_NDK="${ANDROID_NDK_HOME:-$HOME/Library/Android/sdk/ndk/26.1.10909125}"

# Colors for output
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
RED='\033[0;31m'
NC='\033[0m'

echo -e "${GREEN}Project directory:${NC} $PROJECT_DIR"
echo -e "${GREEN}Output directory:${NC} $OUTPUT_DIR"

# Step 1: Check prerequisites
echo ""
echo -e "${YELLOW}Checking prerequisites...${NC}"

if ! command -v go &> /dev/null; then
    echo -e "${RED}Error: Go is not installed. Please install Go 1.21+${NC}"
    exit 1
fi
echo -e "${GREEN}✓ Go found: $(go version)${NC}"

if ! command -v gomobile &> /dev/null; then
    echo "Installing gomobile..."
    go install golang.org/x/mobile/cmd/gomobile@latest
    gomobile init
fi
echo -e "${GREEN}✓ gomobile found${NC}"

if [ ! -d "$ANDROID_NDK" ]; then
    echo -e "${YELLOW}Warning: Android NDK not found at $ANDROID_NDK${NC}"
    echo "Set ANDROID_NDK_HOME environment variable or install Android NDK 26b+"
    exit 1
fi
echo -e "${GREEN}✓ Android NDK found: $ANDROID_NDK${NC}"

# Step 2: Build with gomobile
echo ""
echo -e "${YELLOW}Building with gomobile...${NC}"

cd "$WRAPPER_DIR"

# Download dependencies
echo "Running go mod tidy..."
go mod tidy

# Build for Android
echo "Running gomobile bind..."
gomobile bind \
    -target=android \
    -androidapi=26 \
    -o "$OUTPUT_DIR/waclient.aar" \
    ./cmd/wasmobile

if [ $? -eq 0 ]; then
    echo -e "${GREEN}✓ Build successful!${NC}"
    echo -e "${GREEN}  Output: $OUTPUT_DIR/waclient.aar${NC}"
else
    echo -e "${RED}✗ Build failed${NC}"
    exit 1
fi

# Step 3: Update build.gradle.kts
echo ""
echo -e "${YELLOW}Updating build configuration...${NC}"

sed -i 's|// api(libs.wasmo)|api(libs.wasmo)|' "$PROJECT_DIR/features/waclient/build.gradle.kts"
echo -e "${GREEN}✓ Uncommented wasmo dependency${NC}"

echo ""
echo -e "${GREEN}=== Build Complete! ===${NC}"
echo ""
echo "Next steps:"
echo "1. Run: ./gradlew :app:assembleDebug"
echo "2. The app will use the real WhatsApp Web connection"
echo ""
echo "To rebuild after changes:"
echo "  cd waclient-go-wrapper && ./build.sh"
echo ""
