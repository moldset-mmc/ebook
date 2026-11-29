#include <cstdint>
#include <cstdio>
#include <fstream>
#include <iostream>
#include <string>
#include <vector>
std::string recognize(const char *, const int16_t *, size_t, int);
int main(int argc, char **argv) {
    if (argc != 3) return 2;
    std::ifstream input(argv[2], std::ios::binary | std::ios::ate);
    if (!input) return 2;
    auto len = input.tellg();
    if (len < 2 || len > 45 * 32000 || len % 2 != 0) return 2;
    std::vector<int16_t> samples(size_t(len) / 2);
    input.seekg(0);
    input.read(reinterpret_cast<char *>(samples.data()), len);
    auto result = recognize(argv[1], samples.data(), samples.size(), 4);
    std::cout << result << std::endl;
    return result.empty();
}
